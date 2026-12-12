// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';

export const release = {
  version: 'v6.1.3',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.1.3`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.1.3/Hotspot-Bypass-VPN.apk`,
      sha256: 'd0787048fc36b8b391ca4df38c5e1b6df8cd82d37a8eef6ec29a50322c0ffeeb',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.1.3/HotspotBypassVPNSetup.exe`,
      sha256: '32be61c42478c3ba31b65348cae5cebde1f882190ddea50c2be8f090c0b677c9',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: 'a9a2c2e3f163e6259c7cec7e04fc2cd82e66a8cfb95f0b73cd5021a87dceb85b',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '9e2b2acda543a3ab2301eec2d224b8b71203560f135d9790197b1cfa1feac7bc',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: '98728ed5c57ac1c10670cb32e67e12c5dc763ae94d7288e1d074e388faf19e16',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: '09f602ed6a53a9b061cea3769b6cb1566054a272ab5f1b2479223d16da3480fd',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: '95c8a7a2957ed216b55076d150cad22e12bef22b723158f17882edf0912a79ad',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.1.3/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: 'b21c3100602204e8351e1e4207fc579eaba6d5cba067f2a21bb70597f811ccce',
    },
  },
} as const;
