/*
 * Copyright 2017-2026 Hyland Software, Inc. and its affiliates.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import { randomUUID } from 'node:crypto';
import WebSocket from 'ws';
import { webSocketLogger } from '../../../helpers/logging/logger-builder';
import { formatGraphqlWsError } from './graphql-ws-error';

const GRAPHQL_WS_SUBPROTOCOL = 'graphql-transport-ws';

const MESSAGE = {
    CONNECTION_ACK: 'connection_ack',
    CONNECTION_ERROR: 'connection_error',
    CONNECTION_INIT: 'connection_init',
    ERROR: 'error',
    NEXT: 'next',
    PING: 'ping',
    PONG: 'pong',
    SUBSCRIBE: 'subscribe',
} as const;

export interface GraphQlSubscribePayload {
    query: string;
    variables?: Record<string, unknown>;
    operationName?: string;
}

type GraphQlNextHandler = (data: unknown) => void;
type GraphQlErrorHandler = (error: Error) => void;

interface AckWaiter {
    resolve: () => void;
    reject: (error: Error) => void;
}

export class GraphQlWebSocketClient {
    private ws: WebSocket | undefined;
    private connectionAcknowledged = false;
    private readonly nextHandlers: GraphQlNextHandler[] = [];
    private readonly errorHandlers: GraphQlErrorHandler[] = [];
    private readonly ackWaiters: Set<AckWaiter> = new Set();
    private keepAliveIntervalId: NodeJS.Timeout | undefined;

    constructor(
        private readonly url: string,
        private readonly authorization: string,
        private readonly hostHeader?: string
    ) {}

    connect(): void {
        if (this.ws) {
            return;
        }

        const headers: Record<string, string> = { Authorization: this.authorization };
        if (this.hostHeader) {
            headers.Host = this.hostHeader;
        }

        this.ws = new WebSocket(this.url, GRAPHQL_WS_SUBPROTOCOL, { headers });
        this.ws.on('open', () => {
            this.sendConnectionInit();
            this.startKeepAlive();
        });
        this.ws.on('message', (raw) => this.handleMessage(raw));
        this.ws.on('error', (error) => this.notifyError(formatGraphqlWsError(error)));
        this.ws.on('close', (code, reason) => {
            this.stopKeepAlive();
            this.connectionAcknowledged = false;

            const error = code !== 1000 ? new Error(`WebSocket closed with code ${code}: ${reason.toString()}`) : null;
            if (error) {
                this.notifyError(error);
                this.ackWaiters.forEach((waiter) => waiter.reject(error));
            }
            this.ackWaiters.clear();
            webSocketLogger.debug(`WebSocket closed: code=${code} reason=${reason.toString()}`);
        });
    }

    onNext(handler: GraphQlNextHandler): void {
        this.nextHandlers.push(handler);
    }

    onError(handler: GraphQlErrorHandler): void {
        this.errorHandlers.push(handler);
    }

    async waitForConnectionAck(timeoutMs = 15_000): Promise<void> {
        if (this.connectionAcknowledged) {
            return;
        }

        await new Promise<void>((resolve, reject) => {
            const cleanup = () => {
                clearTimeout(timer);
                this.ackWaiters.delete(waiter);
            };

            const timer = setTimeout(() => {
                cleanup();
                reject(new Error(`GraphQL WebSocket connection_ack not received within ${timeoutMs}ms`));
            }, timeoutMs);

            const waiter: AckWaiter = {
                resolve: () => {
                    cleanup();
                    resolve();
                },
                reject: (e: Error) => {
                    cleanup();
                    reject(e);
                },
            };

            this.ackWaiters.add(waiter);
        });
    }

    async subscribe(payload: GraphQlSubscribePayload, timeoutMs = 15_000): Promise<void> {
        await this.waitForConnectionAck(timeoutMs);

        if (!this.ws || this.ws.readyState !== WebSocket.OPEN) {
            throw new Error('GraphQL WebSocket is not open');
        }

        webSocketLogger.debug(`subscribe ${payload.operationName ?? 'anonymous'}`);
        this.ws.send(
            JSON.stringify({
                id: randomUUID(),
                type: MESSAGE.SUBSCRIBE,
                payload: { ...payload, extensions: {} },
            })
        );
    }

    close(): void {
        const ws = this.ws;
        this.ws = undefined;
        this.connectionAcknowledged = false;
        this.stopKeepAlive();

        if (!ws) {
            return;
        }

        if (ws.readyState === WebSocket.OPEN) {
            ws.close(1000);
        } else if (ws.readyState === WebSocket.CONNECTING) {
            ws.terminate();
        }
    }

    private sendConnectionInit(): void {
        if (!this.ws) {
            throw new Error('GraphQL WebSocket is not initialized');
        }

        webSocketLogger.debug(`connected ${this.url}`);
        this.connectionAcknowledged = false;
        this.ws.send(
            JSON.stringify({
                type: MESSAGE.CONNECTION_INIT,
                payload: { Authorization: this.authorization },
            })
        );
    }

    private handleMessage(raw: WebSocket.RawData): void {
        let message: { type?: string; payload?: unknown };

        try {
            message = JSON.parse(rawDataToString(raw)) as { type?: string; payload?: unknown };
        } catch (err) {
            this.notifyError(
                new Error(
                    `Failed to parse WebSocket message: ${err instanceof Error ? err.message : String(err)}`
                )
            );
            return;
        }

        switch (message.type) {
            case MESSAGE.CONNECTION_ACK:
                webSocketLogger.debug('connection_ack received');
                this.connectionAcknowledged = true;
                this.ackWaiters.forEach((waiter) => waiter.resolve());
                this.ackWaiters.clear();
                break;
            case MESSAGE.CONNECTION_ERROR:
                this.notifyError(new Error(`GraphQL connection error: ${rawDataToString(raw)}`));
                break;
            case MESSAGE.ERROR:
                this.notifyError(
                    new Error(
                        (Array.isArray(message.payload) ? message.payload : [])
                            .map((part) => formatGraphqlWsError(part).message)
                            .join('; ')
                    )
                );
                break;
            case MESSAGE.PING:
                this.ws?.send(JSON.stringify({ type: MESSAGE.PONG, payload: {} }));
                break;
            case MESSAGE.NEXT:
                if (typeof message.payload === 'object' && message.payload !== null) {
                    const payload = message.payload as { data?: unknown; errors?: unknown[] };
                    if (payload.errors?.length) {
                        this.notifyError(
                            new Error(
                                payload.errors
                                    .map((part) => formatGraphqlWsError(part).message)
                                    .join('; ')
                            )
                        );
                        break;
                    }
                    this.nextHandlers.forEach((handler) => handler(payload.data));
                }
                break;
            default:
                webSocketLogger.debug(`ignored GraphQL WS message type: ${message.type ?? 'undefined'}`);
        }
    }

    private notifyError(error: Error): void {
        webSocketLogger.error(`connection error: ${error.message}`);
        this.ackWaiters.forEach((waiter) => waiter.reject(error));
        this.ackWaiters.clear();
        this.errorHandlers.forEach((handler) => handler(error));
    }

    private startKeepAlive(): void {
        this.stopKeepAlive();
        this.keepAliveIntervalId = setInterval(() => {
            if (this.ws?.readyState === WebSocket.OPEN) {
                webSocketLogger.debug('sending keep-alive ping');
                this.ws.send(JSON.stringify({ type: MESSAGE.PING, payload: {} }));
            }
        }, 4_000);
    }

    private stopKeepAlive(): void {
        if (this.keepAliveIntervalId) {
            clearInterval(this.keepAliveIntervalId);
            this.keepAliveIntervalId = undefined;
        }
    }
}

function rawDataToString(raw: WebSocket.RawData): string {
    if (typeof raw === 'string') {
        return raw;
    }
    if (raw instanceof Buffer) {
        return raw.toString();
    }
    if (Array.isArray(raw)) {
        return Buffer.concat(raw).toString();
    }
    return Buffer.from(new Uint8Array(raw)).toString();
}
