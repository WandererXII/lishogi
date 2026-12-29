import { ddloaderHtml } from 'common/spinner';
import { i18n } from './i18n';

interface AISearchResult {
  detectedLanguage: string;
  confidence: number;
}

interface Translator {
  translate(text: string): Promise<string>;
  destroy(): void;
}

interface LanguageDetector {
  detect(text: string): Promise<AISearchResult[]>;
  destroy(): void;
}

declare global {
  const Translator: {
    create(options: any): Promise<Translator>;
    availability(
      options: any,
    ): Promise<'available' | 'downloadable' | 'downloading' | 'unavailable'>;
  };
  const LanguageDetector: {
    create(options?: any): Promise<LanguageDetector>;
  };
  interface Navigator {
    connection?: {
      saveData: boolean;
      type: 'bluetooth' | 'cellular' | 'ethernet' | 'none' | 'wifi' | 'wimax' | 'other' | 'unknown';
    };
  }
}

// to avoid fetching new models for stuff like 'okk', 'suuuuuuure'
const passableConfidence = 0.6;

// links look like english and lower the confidence
const linkRegex = /(?:https?:\/\/|www\.)[!-~]+|\b[\w-]+(?:\.[\w-]+)+\/[!-~]*/gi;

// elements already detected (or being detected), so repeated/overlapping calls skip them
const checkedElements = new WeakSet<HTMLElement>();

// detector, page (`languageCode` on the server) and Translator API use different codes for some languages
const langAliases: Record<string, string> = { iw: 'he', nb: 'no', nn: 'no', fil: 'tl' };

// code to pass to the Translator API: base language, except traditional chinese
function translatorLang(code: string): string {
  if (/^zh-(hant|tw|hk|mo)\b/i.test(code)) return 'zh-Hant';
  const base = code.split('-')[0].toLowerCase();
  return langAliases[base] || base;
}

const baseLang = (code: string): string => translatorLang(code).split('-')[0];

export async function setupTranslator(
  textSelector: string,
  options?: { textSelector?: string },
): Promise<void> {
  const isMetered =
    navigator.connection?.saveData === true || navigator.connection?.type === 'cellular';
  const isSupported = typeof Translator !== 'undefined' && typeof LanguageDetector !== 'undefined';

  if (!isSupported || isMetered) return;

  document.body.classList.add('translator-enabled');

  const targetLang = translatorLang(document.documentElement.lang || 'en');
  const textElements = Array.from(document.querySelectorAll<HTMLElement>(textSelector)).filter(
    el => !checkedElements.has(el),
  );
  if (!textElements.length) return;

  let detector: LanguageDetector | null = null;

  function getText(el: HTMLElement): string {
    const textElement = options?.textSelector
      ? el.querySelector<HTMLElement>(options.textSelector) || el
      : el;
    // biome-ignore lint/performance/useDomNodeTextContent: Translate visible text with rendered line breaks.
    return textElement.innerText.trim();
  }

  try {
    detector = await LanguageDetector.create();

    for (const el of textElements) {
      if (checkedElements.has(el)) continue;
      checkedElements.add(el);
      if (el.nextElementSibling?.classList.contains('translator-container')) continue;

      let cleanText = getText(el).replace(linkRegex, '').trim();
      if (!cleanText) continue;
      // just double the text if it's too short
      if (cleanText.length < 15) cleanText = `${cleanText}\n${cleanText}`;

      const results = await detector.detect(cleanText);

      const confidence = results[0]?.confidence;
      const sourceLang = results[0]?.detectedLanguage;

      if (
        sourceLang &&
        sourceLang !== 'und' &&
        confidence >= passableConfidence &&
        baseLang(sourceLang) !== baseLang(targetLang)
      ) {
        const container = document.createElement('div');
        container.className = 'translator-container';
        el.dataset.sourceLang = translatorLang(sourceLang);

        container.appendChild(translateButton());
        el.insertAdjacentElement('afterend', container);
      }
    }
  } catch (e) {
    console.error('Language detection setup failed', e);
  } finally {
    if (detector) detector.destroy();
  }

  function translateButton(): HTMLElement {
    const btn = document.createElement('a');
    btn.className = 'translate-btn';
    btn.textContent = i18n('translate');
    btn.addEventListener('click', buttonClick);
    return btn;
  }

  function errorText(text: string): HTMLElement {
    const span = document.createElement('span');
    span.className = 'translator-error';
    span.textContent = text;
    return span;
  }

  async function buttonClick(e: Event) {
    const target = e.target as HTMLElement;
    if (!target.matches('.translator-container .translate-btn')) return;

    e.preventDefault();

    const container = target.closest('.translator-container') as HTMLElement;
    const messageElement = container.previousElementSibling as HTMLElement;

    if (!container || !messageElement) return;

    let translator: Translator | null = null;

    try {
      container.innerHTML = ddloaderHtml;
      const progressLabel = document.createElement('small');
      progressLabel.className = 'translator-progress-label';
      container.appendChild(progressLabel);

      const cleanText = getText(messageElement);
      const sourceLang = messageElement.dataset.sourceLang || 'en';

      const availability = await Translator.availability({
        sourceLanguage: sourceLang,
        targetLanguage: targetLang,
      });

      if (availability === 'unavailable') {
        container.replaceChildren(errorText(i18n('translationUnavailable')));
        return;
      }

      console.debug(`Translating from ${sourceLang} to ${targetLang}:\n`, cleanText);
      translator = await Translator.create({
        sourceLanguage: sourceLang,
        targetLanguage: targetLang,
        monitor(m: any) {
          m.addEventListener('downloadprogress', (p: any) => {
            const pct = Math.floor((p.loaded / (p.total || 1)) * 100);
            // to not show percentages on subsequent runs
            if (pct > 0 && pct < 100) {
              progressLabel.textContent = `${pct}%`;
            } else {
              progressLabel.textContent = '';
            }
          });
        },
      });

      const result = await translator.translate(cleanText);

      const resultEl = document.createElement('div');
      resultEl.className = 'translated-text';
      resultEl.textContent = result;

      container.innerHTML = '';
      container.appendChild(resultEl);
    } catch (err) {
      console.error('Translation Error:', err);
      // keep a button, so a temporary failure (e.g. model download) can be retried
      container.replaceChildren(errorText(i18n('error.unknown')), translateButton());
    } finally {
      if (translator) translator.destroy();
    }
  }
}
