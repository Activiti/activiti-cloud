# activiti-cloud

[![Join Us in Gitter](https://badges.gitter.im/Activiti/Activiti7.svg)](https://gitter.im/Activiti/Activiti7?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge&utm_content=badge)
[![CI](https://github.com/Activiti/activiti-cloud/actions/workflows/main.yml/badge.svg)](https://github.com/Activiti/activiti-cloud/actions/workflows/main.yml)
[![Codacy Badge](https://api.codacy.com/project/badge/Grade/05862b3db7344b24b4509d266df77c3a)](https://www.codacy.com/gh/Activiti/activiti-cloud?utm_source=github.com&utm_medium=referral&utm_content=Activiti/activiti-cloud&utm_campaign=Badge_Grade)
[![ASL 2.0](https://img.shields.io/hexpm/l/plug.svg)](https://github.com/Activiti/activiti-cloud/blob/master/LICENSE.txt)
[![CLA](https://cla-assistant.io/readme/badge/Activiti/activiti-cloud)](https://cla-assistant.io/Activiti/activiti-cloud)
[![security status](https://www.meterian.io/badge/gh/Activiti/activiti-cloud/security)](https://www.meterian.io/report/gh/Activiti/activiti-cloud)
[![stability status](https://www.meterian.io/badge/gh/Activiti/activiti-cloud/stability)](https://www.meterian.io/report/gh/Activiti/activiti-cloud)
[![licensing status](https://www.meterian.io/badge/gh/Activiti/activiti-cloud/licensing)](https://www.meterian.io/report/gh/Activiti/activiti-cloud)

Activiti Cloud libraries and Spring Boot starters.

Activiti releases and snapshots are downloaded from public Cloudsmith repositories without credentials. Maven Central remains the source for third-party dependencies and plugins.

## CI/CD

Running on GH Actions.

For Dependabot PRs to be validated by CI, the label "CI" should be added to the PR.

Requires the following variables to be set:

| Name              | Description                                                      |
| ----------------- | ---------------------------------------------------------------- |
| BOT_APP_CLIENT_ID | Client ID of the GitHub App used to push tags and open/merge PRs |

The GitHub App must be installed on `Activiti/activiti-cloud`, `Activiti/activiti-cloud-full-chart`
and `Alfresco/hxp-common-libraries` with read & write access to Contents, Pull requests and Issues.

Requires the following secrets to be set:

| Name                         | Description                         |
| ---------------------------- | ----------------------------------- |
| BOT_APP_PRIVATE_KEY          | Private key of the GitHub App       |
| BOT_GITHUB_USERNAME          | Git author name for release commits |
| DOCKERHUB_USERNAME           | Docker Hub repository username      |
| DOCKERHUB_PASSWORD           | Docker Hub repository password      |
| SLACK_NOTIFICATION_BOT_TOKEN | Token to notify slack on failure    |

CI publishes Maven artifacts to Cloudsmith only: preview snapshots go to `activiti-snapshots`, and develop alpha releases go to `activiti-releases`.

### Maven repositories

- Local builds need no credentials and no `settings.xml`. The POM resolves from Maven Central and the public Cloudsmith `activiti-releases` and `activiti-snapshots` repositories.
- CI runs Maven with [settings.xml](settings.xml). Its mirror (`mirrorOf *`) sends all requests to the Cloudsmith `cic-ext-pull-through` cache, so all dependencies go through the Cloudsmith supply-chain policies.
- The `cloudsmith-auth` action uses GitHub OIDC as `activiti-activiti-cloud` to provide temporary `CLOUDSMITH_USERNAME` and `CLOUDSMITH_API_KEY` credentials. No Cloudsmith secret is necessary. Set the GitHub Actions variable `CLOUDSMITH_NAMESPACE` to `hyland`. Jobs that run Maven need the `id-token: write` permission.
- If a Cloudsmith policy quarantines a dependency, the CI build fails but a local build can pass. Ask the Cloudsmith administrators to review the package.

## Preview Propagation

This repository includes an automated **Preview Propagation** mechanism for testing cross-module integration with downstream repositories like hxp-common-libraries. When working on features that span multiple modules:

1. Add labels `preview` + `preview-propagation` to your PR
2. The system automatically builds a preview version and creates a test PR in hxp-common-libraries
3. Test the integration in the downstream PR
4. When your source PR closes/merges, the test PR automatically closes

This eliminates manual version bumping and cleanup while ensuring integration changes are validated before merge.

## Formatting

The local `.editorconfig` file is leveraged for automated formatting.

See documentation at [pre-commit](https://github.com/Alfresco/alfresco-build-tools/tree/master/docs#pre-commit).

To run all hooks locally:

```sh
pre-commit run -a
```
