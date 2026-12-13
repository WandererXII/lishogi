import { memoize } from './common';

const styles = memoize(() => getComputedStyle(document.documentElement));

export const cssVar = (name: string): string => {
  return styles().getPropertyValue(name).trim();
};

const htmlClasses = document.documentElement.classList;
export const isLight: boolean =
  htmlClasses.contains('light') ||
  htmlClasses.contains('light-new') ||
  htmlClasses.contains('custom-light') ||
  (htmlClasses.contains('system') && window.matchMedia('(prefers-color-scheme: light)').matches);
