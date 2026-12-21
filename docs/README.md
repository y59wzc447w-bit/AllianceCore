# HolikFake website

Static Minecraft server website for **https://HolyFake.com/**.

## Publish with GitHub Pages
1. Open https://github.com/y59wzc447w-bit/AllianceCore/settings/pages
2. Under **Build and deployment**, choose **Deploy from a branch**.
3. Select branch **main** and folder **/docs**, then Save.
4. In **Custom domain**, enter `HolyFake.com` and Save (the `CNAME` file is also included).
5. After DNS records resolve, enable **Enforce HTTPS**.

## DNS records for the apex domain
At the registrar/DNS provider for HolyFake.com, add four `A` records with host/name `@`:
- 185.199.108.153
- 185.199.109.153
- 185.199.110.153
- 185.199.111.153

For `www`, add a `CNAME` record with host `www` and target `y59wzc447w-bit.github.io`. Remove conflicting records for the same host. DNS changes may take up to 24 hours to propagate. HTTPS can take additional time while GitHub provisions a certificate.

## Server information
Minecraft Java 1.21.11  
Server address: `holikfake.play.minekube.net`

The online counter queries the public mcsrvstat.us status API every 60 seconds. If that service cannot reach the server, the site still shows the connection address.
