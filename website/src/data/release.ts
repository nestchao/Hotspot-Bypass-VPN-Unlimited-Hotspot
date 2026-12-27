// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';
// Counts visits without cookies. The numbers per day are on this address, after signing in.
export const COUNTER = 'https://hotspot-bypass.goatcounter.com';

export const release = {
  version: 'v6.2.2',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.2.2`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.2.2/Hotspot-Bypass-VPN.apk`,
      sha256: 'cff4792ce39749539d4234bf8fa6f5058726b863f67bdaf4fed81c7851e7cbac',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.2.2/HotspotBypassVPNSetup.exe`,
      sha256: '6b2d463e1857f6ecc430e08d63e7aba179dad15eebfa9fecf329ca4f652f65e0',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: 'afec8424df91647d9ffc2a4d6154ddede7abe2ec5540e1b4e45cd108cfb50e80',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '65c18e33d1874dee5d1cd1f85c0f5956783bedce52998995813d7e60f8b045d3',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: '2cdb554c1717fb62c0a8dddf59c6b49bff2319d89a84999a2002e21b1234a38a',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: '669d7a3ef79fa1d099f956b193d609bc0c69717114d356bf16e59d8ad54bbb42',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: 'e1c6050204c28d1b7db45ec32211612e76cfd1e24a31aa96264bf8f5a42d6ca9',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.2.2/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: 'e2dfeefbbb82220be0482e9faf2dda4c77fa7414582fdc0ca519d4e1da2739e5',
    },
  },
} as const;
