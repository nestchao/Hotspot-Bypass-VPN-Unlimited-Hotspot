// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';

export const release = {
  version: 'v6.1.0',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.1.0`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.1.0/Hotspot-Bypass-VPN.apk`,
      sha256: '8e9c1c9123e7f35cfe85c4cf4c2283c56a75c19f9fd89fd0c01f111569b63571',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.1.0/HotspotBypassVPNSetup.exe`,
      sha256: '6819b47a715e4eaab2ab83d4f70e3efd2f6c415287acfa5960eec0466904eb8d',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: '2037a696db446033b110fe250967692dcb8cb93470121066f4c9d6609a0681b8',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '9a4d9d195cfc45ddd42b4ce6eed7585cfc2711c5787b8198678aa518394c3ab4',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: '52eb3e3eb86e228892236ed362dba59e038d54b411c412ba430f25c9565da15a',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: 'c265855042b7f3ca10ff6249ba45a8269a0c79a510078d5c0b2124263f560b7b',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: 'a172c38244bb7bfc923eff8c8bb045ab6b589417039d9524dfe3aa7b7278f2e6',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.1.0/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: 'eed5add3b5cf3df2b30be4038008c3ddbfdbbbc3bb3079210b4ad3caa604a115',
    },
  },
} as const;
