import {MetadataRefreshType} from './metadata-refresh-type.enum';
import {MetadataRefreshOptions} from './metadata-refresh-options.model';

export interface MetadataRefreshRequest {
  refreshType: MetadataRefreshType;
  libraryId?: number;
  bookIds?: number[];
  refreshOptions?: MetadataRefreshOptions;
  /** Tsundoku: the usual options, but with this replace mode (Fix Match). */
  replaceModeOverride?: 'REPLACE_ALL' | 'REPLACE_MISSING' | 'REPLACE_WHEN_PROVIDED';
}
