<!--
Copyright (c) 2021 LG Electronics
SPDX-License-Identifier: AGPL-3.0-only
 -->
<p align='right'>
  <a href="https://github.com/fosslight/fosslight_system/blob/main/docs/README_kor.md">[Kor]</a>
</p>

# FOSSLight Hub

[![GitHub license](https://img.shields.io/github/license/fosslight/fosslight.svg)](https://github.com/fosslight/fosslight/blob/main/LICENSE) [![GitHub release](https://img.shields.io/github/release/fosslight/fosslight.svg)](https://GitHub.com/fosslight/fosslight/releases/) [![Website shields.io](https://img.shields.io/website-up-down-green-red/http/demo.fosslight.org.svg)](http://demo.fosslight.org/) [![Guide](http://img.shields.io/badge/-doc-blue?style=flat-square&logo=github&link=https://fosslight.org/fosslight-guide-en/)](https://fosslight.org/fosslight-guide-en/) [![Dev Guide](https://img.shields.io/badge/Springboot-6DB33F?style=flat-square&logo=Spring&logoColor=white)](https://fosslight.org/fosslight-guide-en/features/1_developer.html)


<a href="https://fosslight.org"><img src="https://user-images.githubusercontent.com/50347670/115320108-287aeb80-a1bc-11eb-869b-5ef9431ac3d3.png" width="96"></a> 
---
FOSSLight Hub helps you use the open source software compliantly and securely by managing open source, license and also vulnerability. Also it can process the OSC (Open Source Compliance) process by managing BOM for each project and track issues on open source license obligations and vulnerabilities.

## Features
- **Open Source/License**
  - Manage of open source information
  - Manage license restrictions and vulnerabilities
  - Register bulk open source and license
- **Compliance Process**
  - All-in-one open source compliance process
  - Generate open source notice and verify the disclosed source
  - Issue tracking
- **Vulnerability**
  - Search vulnerability
  - Monitor vulnerabilities of project (Mailing)
- **Self-Check**
  - Analyze open source
  - Detect automatically license
  - Check license obligations and vulnerabilities
- **SBOM**
  - Manage open source and proprietary software
  - Search projects by software
  - Support SPDX (ISO standard)
- **Supply Chain**
  - Manage 3rd party software
  - Register 3rd party agreement
  - Manage as a project
  
## Documentation
- [Release Note](https://github.com/fosslight/fosslight_system/blob/main/RELEASE_NOTES.md) 
- [Change Log](https://github.com/fosslight/fosslight_system/blob/main/CHANGELOG.md)
- [FOSSLight guide](https://fosslight.org/fosslight-guide-en/)
     We provide the guide for the installation and how to use it.    

## Demo site
You can experience FOSSLight Hub through the **[Demo site](https://demo.fosslight.org/)**.  
Please visit the Demo site and try out the many features of the FOSSLight Hub first-hand!  
- ID and Password for Demo site are described in **[FOSSLight guide](https://fosslight.org/fosslight-guide-en/)**.

## Contributing
We always welcome your contributions. Please see the [CONTRIBUTING guide](CONTRIBUTING.md) for how to contribute.

## License
Copyright (c) 2021 LG Electronics  
FOSSLight is released under [AGPL-3.0-only](LICENSE).

## Contributors
<a href="https://github.com/fosslight/fosslight/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=fosslight/fosslight" />
</a>

## JWT Secret Key Configuration

For security reasons, the JWT signing key must be configured externally instead of being stored in the source code.
Set the `TOKEN_SECRET_KEY` environment variable before starting the application.
Generate a secure random key using:

openssl rand -hex 48

## Tomcat Deployment (WAR)

For Tomcat deployments, add the following configuration to the environment script (e.g., `env.sh` or `setenv.sh`) loaded when Tomcat starts:
export TOKEN_SECRET_KEY='your-generated-secret-key'
Restart Tomcat after updating the configuration.

## Other Deployment Environments

Configure `TOKEN_SECRET_KEY` as an environment variable in the application runtime environment.
For example, when starting the application directly:
export TOKEN_SECRET_KEY='your-generated-secret-key'
java -jar application.jar

For Docker or other container-based deployments, configure `TOKEN_SECRET_KEY` through the container environment settings or an environment file.

**Important:**
- Use a unique, randomly generated key for each deployment environment.
- Do not commit the actual secret key to the source repository.
- Keep the key confidential and restrict access to it.
- Changing the key invalidates existing JWTs and may require existing API tokens to be regenerated.