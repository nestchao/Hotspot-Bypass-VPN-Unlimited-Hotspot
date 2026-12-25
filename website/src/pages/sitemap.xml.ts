import { href } from '../i18n';
import { SITE } from '../data/structured';

export const GET = () => {
  const url = (lang: 'en' | 'zh', page: string) => SITE + href(lang, page);
  const pages = ['/', '/guide/', '/download/', '/faq/'];
  const links = (page: string) => [['en', url('en', page)], ['zh-CN', url('zh', page)], ['x-default', url('en', page)]].map(([l, u]) => `<xhtml:link rel="alternate" hreflang="${l}" href="${u}"/>`).join('');
  const body = pages.flatMap((p) => (['en', 'zh'] as const).map((l) => `<url><loc>${url(l, p)}</loc>${links(p)}</url>`)).join('\n');
  return new Response(`<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">\n${body}\n</urlset>\n`, { headers: { 'Content-Type': 'application/xml' } });
};
