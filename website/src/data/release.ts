// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';
// Counts visits without cookies. The numbers per day are on this address, after signing in.
export const COUNTER = 'https://hotspot-bypass.goatcounter.com';

export const release = {
  version: 'v6.2.0',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.2.0`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.2.0/Hotspot-Bypass-VPN.apk`,
      sha256: 'e521d3e80122e938df02efc91b90abd79624a89c167a4fc88486bbe2d4e1fb03',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.2.0/HotspotBypassVPNSetup.exe`,
      sha256: 'b62ed1cc9aff65beb02c2e24dd18101e898f97aad0df1c3b4787ac18810693e3',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: '893ce428fc8b9a95a16b4177b149e8b46c3497f68bbfbebe4ddc0dbc6cc898b4',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '407c28a16aa5ca4f8efb610c370db11d8022c8e4f49c4902d3d3142deadd7510',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: 'bc3239feef523cb4b29d6afbedea8325261a7e16be622616dee3f3e31c91e11b',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: '491169fbb89a8680de9e95ea9fdbf74ad8848c1eaf6836175db68b75440ad810',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: 'b42af0130318436a41b793d166a907bb53c309ae48b9ff4670e5b451d0a91d64',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.2.0/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: '5107304455cf8665d2fb27702748ac2ef89519309f755fc8d0c27a4ddf5b0b84',
    },
  },
} as const;
