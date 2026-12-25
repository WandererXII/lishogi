export function urlWithParams(
  base: string,
  params: Record<string, string | boolean | undefined | null | number>,
): string {
  const searchParams = new URLSearchParams();
  for (const k of Object.keys(params)) {
    let value = params[k];
    if (value !== undefined && value !== null) {
      if (typeof value === 'boolean') value = value ? '1' : '0';
      searchParams.append(k, value as string);
    }
  }
  const queryString = searchParams.toString();
  return queryString ? `${base}?${queryString}` : base;
}
