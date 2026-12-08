// Update this file for each new release. Every page reads its links and hashes from here.
export const REPO = 'https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot';

export const release = {
  version: 'v6.1.1',
  date: { en: 'December 2026', zh: '2026 年 12 月' },
  notes: `${REPO}/releases/tag/v6.1.1`,
  files: {
    apk: {
      name: 'Hotspot-Bypass-VPN.apk',
      url: `${REPO}/releases/download/v6.1.1/Hotspot-Bypass-VPN.apk`,
      sha256: '8e9c1c9123e7f35cfe85c4cf4c2283c56a75c19f9fd89fd0c01f111569b63571',
    },
    installer: {
      name: 'HotspotBypassVPNSetup.exe',
      url: `${REPO}/releases/download/v6.1.1/HotspotBypassVPNSetup.exe`,
      sha256: '3df69db5c0bdaccd8dd69a4e0a20662e3bdce96afc1024c956fdb8932befd962',
    },
    zip: {
      name: 'Hotspot_Bypass_VPN_Windows.zip',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Windows.zip`,
      sha256: 'b3c4225f1be38911780f9f71869edb70efb02d25f45fb3702e225de58397ed92',
    },
    zipArm64: {
      name: 'Hotspot_Bypass_VPN_Windows_ARM64.zip',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Windows_ARM64.zip`,
      sha256: '99764e813bf525b271450a31ef333a80e3f977dbfcc82cff63af0495e0b15dcc',
    },
    appimage: {
      name: 'Hotspot_Bypass_VPN_Linux-x86_64.AppImage',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Linux-x86_64.AppImage`,
      sha256: '270edd764a297ef20dfb1ed2192df7eef65a69e7e30a2f2bc314c7de6e3cdcef',
    },
    appimageArm64: {
      name: 'Hotspot_Bypass_VPN_Linux-aarch64.AppImage',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Linux-aarch64.AppImage`,
      sha256: '444e8f8dced084a42bd241548558b9003199893bdeeab88889e2585a34267568',
    },
    deb: {
      name: 'Hotspot_Bypass_VPN_Linux_amd64.deb',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Linux_amd64.deb`,
      sha256: 'd1ab2d10ff65b5671652d10f1ac76462e0f730b4d6255698e4a8e0ca08f706ba',
    },
    debArm64: {
      name: 'Hotspot_Bypass_VPN_Linux_arm64.deb',
      url: `${REPO}/releases/download/v6.1.1/Hotspot_Bypass_VPN_Linux_arm64.deb`,
      sha256: 'e4c88a02eabf6091bd2b13ca4963328f8e371d2de9d0144cd7827ff2faec807b',
    },
  },
} as const;
