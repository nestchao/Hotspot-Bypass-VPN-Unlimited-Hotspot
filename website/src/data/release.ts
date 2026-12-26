// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';
// Counts visits without cookies. The numbers per day are on this address, after signing in.
export const COUNTER = 'https://hotspot-bypass.goatcounter.com';

export const release = {
  version: 'v6.2.1',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.2.1`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.2.1/Hotspot-Bypass-VPN.apk`,
      sha256: 'a7154e8a3778066609ce74148b60be258974947558bcee2a626085c3f9c79147',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.2.1/HotspotBypassVPNSetup.exe`,
      sha256: '187ad9def28e9ca26b24d840284a7d5927e3e5d119967c83551f0476f8a1e6da',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: 'fa01ecd9fbb3b0d65cfe80dfd70910508450f6768447b5b92bd38d72c8dab7d8',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '2f7e836feca7641db81b5be7ce3c4816d4da22d19996abfc997fd88c342a8301',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: 'aae3b94831c2d1f9ea1ec51383ab20ffd754d87e8afda22707abf636c907217c',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: 'e07984191e4fc3a8a7eefdb009b122542ce34e762d3a2d518f11db91aad67959',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: '6fb22f09f59fb389a43cf8d286beba008cdfb1ed217523ebc0441002087457f2',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.2.1/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: '0acb0540a2c3cb6ffe493d27001aa2698b10efe051ae5914233c62f9b3dd1814',
    },
  },
} as const;
