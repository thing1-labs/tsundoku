// Tsundoku F5: ebook and audiobook editions of the same work.

export type EditionConfidence = 'HIGH' | 'MEDIUM';

export interface EditionBook {
  id: number;
  title: string | null;
  subtitle: string | null;
  authors: string[];
  seriesName: string | null;
  seriesNumber: number | null;
  formats: string[];
  narrator: string | null;
  coverUpdatedOn: string | null;
}

export interface EditionSuggestion {
  confidence: EditionConfidence;
  reasons: string[];
  ambiguous: boolean;
  audiobook: EditionBook;
  ebook: EditionBook;
}

export interface CombineEditionsVariables {
  ebookBookId: number;
  audiobookBookId: number;
}
