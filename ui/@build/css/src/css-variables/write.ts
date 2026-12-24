import { writeIfChanged } from '@build/helpers/util';

export async function writeGenerated(filepath: string, data: string): Promise<string[]> {
  return (await writeIfChanged(filepath, data)) ? [filepath] : [];
}
