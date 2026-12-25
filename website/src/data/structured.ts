// What search engines and AI assistants read about the project (schema.org).
import { t, href, asset, type Lang } from '../i18n';
import { REPO, release } from './release';

export const SITE = 'https://nestchao.github.io';
const plain = (html: string) => html.replace(/<[^>]+>/g, '');
const abs = (path: string) => SITE + path;

export const appData = (lang: Lang) => ({
  '@type': 'SoftwareApplication',
  '@id': abs(href('en', '/')) + '#app',
  name: 'Hotspot Bypass VPN',
  description: t(lang).meta.home.desc,
  url: abs(href(lang, '/')),
  image: abs(asset('images/app_logo.png')),
  screenshot: [abs(asset('images/screenshot-host.jpg')), abs(asset('images/screenshot-client.jpg'))],
  applicationCategory: 'UtilitiesApplication',
  operatingSystem: 'Android 7.0+, Windows 10, Windows 11, Linux',
  softwareVersion: release.version.slice(1),
  downloadUrl: abs(href(lang, '/download/')),
  releaseNotes: release.notes,
  license: `${REPO}/blob/master/LICENSE`,
  isAccessibleForFree: true,
  offers: { '@type': 'Offer', price: '0', priceCurrency: 'USD' },
  featureList: t(lang).features.items.map((f) => `${f.title}: ${f.body}`),
  author: { '@type': 'Person', name: 'nestchao', url: 'https://github.com/nestchao' },
  sameAs: [REPO],
});

export const faqData = (lang: Lang) => ({
  '@type': 'FAQPage',
  mainEntity: t(lang).faq.items.map((i) => ({ '@type': 'Question', name: i.q, acceptedAnswer: { '@type': 'Answer', text: plain(i.a) } })),
});

export const guideData = (lang: Lang) => {
  const v = t(lang).guide.video;
  return (['phone', 'laptop'] as const).map((name) => ({
    '@type': 'VideoObject',
    name: v[name],
    description: v.steps[name].map((s, i) => `${i + 1}. ${s}`).join(' '),
    thumbnailUrl: abs(asset(`howto/${name}-${lang}-6.webp`)),
    contentUrl: abs(asset(`howto/${name}-${lang}.mp4`)),
    uploadDate: '2026-12-26T00:00:00+08:00',
    duration: name === 'phone' ? 'PT38S' : 'PT37S',
    inLanguage: lang === 'zh' ? 'zh-CN' : 'en',
  }));
};
