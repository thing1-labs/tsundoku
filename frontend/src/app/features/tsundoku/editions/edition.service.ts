import {HttpClient, HttpParams} from '@angular/common/http';
import {inject, Service} from '@angular/core';
import {mutationOptions} from '@tanstack/angular-query';
import {lastValueFrom} from 'rxjs';

import {API_CONFIG} from '../../../core/config/api-config';
import {bookCommandScopes} from '../../book/data/book-command-keys';
import {AttachBookFilesResult} from '../../book/data/book-command.models';
import {applyBookQueryChangeSet} from '../../book/data/book-query-cache';
import {readingQueryKeys} from '../../reading/data/reading-query-keys';
import {legacyBookCachePatches, withLegacyBookCache} from '../../book/service/book-command-legacy-adapter';
import {CombineEditionsVariables, EditionSuggestion} from './edition.models';

@Service()
export class EditionService {
  private readonly http = inject(HttpClient);
  private readonly url = `${API_CONFIG.BASE_URL}/api/v1/tsundoku/editions`;

  suggestions(libraryId: number): Promise<EditionSuggestion[]> {
    const params = new HttpParams().set('libraryId', libraryId);
    return lastValueFrom(this.http.get<EditionSuggestion[]>(`${this.url}/suggestions`, {params}));
  }

  dismiss(variables: CombineEditionsVariables): Promise<void> {
    return lastValueFrom(this.http.post<void>(`${this.url}/dismiss`, variables));
  }

  /**
   * Combine the audiobook book into the ebook book. The server answers like attach-file does,
   * so the same cache updates apply.
   */
  combine() {
    return withLegacyBookCache(mutationOptions({
      mutationKey: ['tsundoku', 'editions', 'combine'] as const,
      scope: bookCommandScopes.deletion,
      mutationFn: (variables: CombineEditionsVariables) =>
        lastValueFrom(this.http.post<AttachBookFilesResult>(`${this.url}/combine`, variables)),
      onSettled: (data, _error, {ebookBookId, audiobookBookId}, _onMutateResult, {client}) => Promise.all([
        applyBookQueryChangeSet(client, {
          changedBookIds: [ebookBookId, audiobookBookId],
          deletedBookIds: data?.deletedSourceBookIds ?? [],
        }),
        ...[ebookBookId, audiobookBookId].map(bookId =>
          client.invalidateQueries({queryKey: readingQueryKeys.file(bookId)})),
      ]),
    }), (client, result: AttachBookFilesResult, variables: CombineEditionsVariables) =>
      legacyBookCachePatches.attachBookFiles(client, result, {
        targetBookId: variables.ebookBookId,
        sourceBookIds: [variables.audiobookBookId],
        moveFiles: false,
      }));
  }
}
