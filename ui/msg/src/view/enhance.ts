import { expandMentions, linkRegex, linkReplace, newLineRegex } from 'common/rich-text';
import { escapeHtml } from 'common/string';

const imgurRegex = /https?:\/\/(?:i\.)?imgur\.com\/(?!gallery\b)(\w{7})(?:\.jpe?g|\.png|\.gif)?/;
const giphyRegex =
  /https:\/\/(?:media\.giphy\.com\/media\/|giphy\.com\/gifs\/(?:\w+-)*)(\w+)(?:\/giphy\.gif)?/;

const img = (src: string): string => `<img src="${src}"/>`;

const aImg = (src: string): string => linkReplace(src, img(src));

const expandImgur = (url: string): string | undefined =>
  imgurRegex.test(url)
    ? url.replace(imgurRegex, (_, id) => aImg(`https://i.imgur.com/${id}.jpg`))
    : undefined;

const expandGiphy = (url: string): string | undefined =>
  giphyRegex.test(url)
    ? url.replace(giphyRegex, (_, id) => aImg(`https://media.giphy.com/media/${id}/giphy.gif`))
    : undefined;

const expandImage = (url: string): string | undefined =>
  /\.(jpg|jpeg|png|gif)$/.test(url) ? aImg(url) : undefined;

const expandLink = (url: string) => linkReplace(url, url.replace(/^https?:\/\//, ''));

const expandUrl = (url: string) =>
  expandImgur(url) || expandGiphy(url) || expandImage(url) || expandLink(url);

const expandUrls = (html: string) =>
  html.replace(linkRegex, (_, space: string, url: string) => `${space}${expandUrl(url)}`);

// a URL may contain @name, it must not become a mention
const expandMentionsOutsideLinks = (html: string) =>
  html
    .split(/(<a\b[^>]*>.*?<\/a>)/)
    .map((part, i) => (i % 2 ? part : expandMentions(part)))
    .join('');

export const msgEnhance = (str: string): string =>
  expandMentionsOutsideLinks(expandUrls(escapeHtml(str))).replace(newLineRegex, '<br>');
