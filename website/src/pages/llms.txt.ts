// A plain summary for AI assistants: https://llmstxt.org
import { t, href } from '../i18n';
import { SITE } from '../data/structured';
import { REPO, release } from '../data/release';

export const GET = () => {
  const d = t('en'), plain = (s: string) => s.replace(/<[^>]+>/g, '');
  const page = (p: string) => SITE + href('en', p);
  return new Response(`# Hotspot Bypass VPN

> ${d.meta.home.desc}

Current version: ${release.version}. Price: free. License: MIT. Source code: ${REPO}

How it works: ${plain(d.how)}

## Pages

- [Setup guide](${page('/guide/')}): ${d.meta.guide.desc}
- [Download](${page('/download/')}): ${d.meta.download.desc}
- [FAQ](${page('/faq/')}): ${d.meta.faq.desc}

## Set up

${(['host', 'android', 'windows', 'linux', 'console'] as const).map((k) => `### ${d.guide.tabs[k].replace(/^1\. /, '')}\n\n${d.guide.panels[k].steps.map((s, i) => `${i + 1}. ${s.title}. ${plain(s.body)}`).join('\n')}`).join('\n\n')}

## Questions

${d.faq.items.map((i) => `**${i.q}** ${plain(i.a)}`).join('\n\n')}
`, { headers: { 'Content-Type': 'text/plain; charset=utf-8' } });
};
