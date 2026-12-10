/**
 * Field checks for the metadata editor. It saved Pages -5, Series # -1 and ISBN "abc" and then
 * showed them (hl-67n.103.6). Returns the keys of the fields that are wrong; empty means fine.
 * Empty fields are always fine: they mean "unknown".
 */
export type CheckedField = 'pageCount' | 'seriesNumber' | 'seriesTotal' | 'isbn10' | 'isbn13';

/** What the editor's form holds for these fields: text from inputs, numbers from loaded metadata. */
export type FieldValue = string | number | null | undefined;

export interface CheckedValues {
  pageCount?: FieldValue;
  seriesNumber?: FieldValue;
  seriesTotal?: FieldValue;
  isbn10?: FieldValue;
  isbn13?: FieldValue;
}

const blank = (v: FieldValue) => v === null || v === undefined || String(v).trim() === '';
const isbnDigits = (v: FieldValue) => String(v).replace(/[\s-]/g, '');

export function invalidMetadataFields(v: CheckedValues): CheckedField[] {
  const bad: CheckedField[] = [];
  if (!blank(v.pageCount) && !/^[1-9]\d*$/.test(String(v.pageCount).trim())) bad.push('pageCount');
  // Series #0 (prequels) and fractions (1.5 for a novella) are real.
  if (!blank(v.seriesNumber) && !/^\d+(\.\d+)?$/.test(String(v.seriesNumber).trim())) bad.push('seriesNumber');
  if (!blank(v.seriesTotal) && !/^[1-9]\d*$/.test(String(v.seriesTotal).trim())) bad.push('seriesTotal');
  if (!blank(v.isbn10) && !/^\d{9}[\dXx]$/.test(isbnDigits(v.isbn10))) bad.push('isbn10');
  if (!blank(v.isbn13) && !/^\d{13}$/.test(isbnDigits(v.isbn13))) bad.push('isbn13');
  return bad;
}
