# Third-party components bundled by the Linux packages

The m3vpn package ships the following upstream proxy cores and data files.
They are separate works with their own licenses; the m3vpn source tree does
not relicense them. License texts are installed next to the package license.

| Component | Source | License | Installed license |
|---|---|---|---|
| Xray-core | https://github.com/XTLS/Xray-core | MPL-2.0 | `LICENSE.xray` |
| hiddify-sing-box | https://github.com/hiddify/hiddify-sing-box | GPL-3.0-or-later | `LICENSE.sing-box` |
| GeoIP / GeoSite data | https://github.com/Loyalsoldier/v2ray-rules-dat | GPL-3.0 | `LICENSE.geo` |

Versions and binary hashes are pinned in `sidecars/versions.json`. The release
workflow runs `scripts/check-sidecars.sh` and `scripts/check-licenses.sh`
before packages are built.

Paths inside the installed package:

```text
/usr/share/licenses/m3vpn/LICENSE
/usr/share/licenses/m3vpn/LICENSE.xray
/usr/share/licenses/m3vpn/LICENSE.sing-box
/usr/share/licenses/m3vpn/LICENSE.geo
/usr/share/doc/m3vpn/THIRD-PARTY.md
```

If you redistribute the package, keep these files and satisfy the upstream
license terms. Xray-core and the geo data are not covered by the m3vpn MIT
license.
