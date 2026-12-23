let numberFormatter: false | Intl.NumberFormat | null = false;

export const numberFormat = (n: number): string => {
  if (numberFormatter === false)
    numberFormatter = window.Intl && Intl.NumberFormat ? new Intl.NumberFormat() : null;
  if (numberFormatter === null) return n.toString();
  return numberFormatter.format(n);
};
