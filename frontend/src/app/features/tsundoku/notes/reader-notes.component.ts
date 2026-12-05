import {ChangeDetectionStrategy, Component, inject, input} from '@angular/core';
import {toObservable, toSignal} from '@angular/core/rxjs-interop';
import {DatePipe} from '@angular/common';
import {RouterLink} from '@angular/router';
import {TranslocoDirective} from '@jsverse/transloco';
import {catchError, map, of, switchMap} from 'rxjs';

import {NotebookService} from '../../notebook/service/notebook.service';
import {NotebookEntry} from '../../notebook/model/notebook.model';

const TYPES = ['NOTE', 'HIGHLIGHT', 'BOOKMARK'];
const MAX = 100;

/** Tsundoku: what the reader kept in this book, on the book page's Notes tab (hl-67n.82). */
@Component({
  selector: 'app-reader-notes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [DatePipe, RouterLink, TranslocoDirective],
  template: `
    @if (entries().length) {
      <section *transloco="let t; prefix: 'tsundoku.readerNotes'">
        <h4>{{ t('title') }}</h4>
        <ul>
          @for (e of entries(); track e.type + e.id) {
            <li>
              <span class="kind">{{ t('kind.' + e.type) }}@if (e.chapterTitle) { · {{ e.chapterTitle }} } · {{ e.createdAt | date: 'mediumDate' }}</span>
              @if (e.text) { <blockquote>{{ e.text }}</blockquote> }
              @if (e.note) { <p>{{ e.note }}</p> }
            </li>
          }
        </ul>
        <a routerLink="/notebook">{{ t('all') }}</a>
      </section>
    }
  `,
  styles: [`
    section { padding: 0.75rem 1rem 1rem; }
    h4 { margin: 0 0 0.5rem; }
    ul { list-style: none; margin: 0 0 0.75rem; padding: 0; display: grid; gap: 0.6rem; }
    li { padding: 0.6rem 0.75rem; border-radius: 6px; background: var(--p-content-hover-background); overflow-wrap: anywhere; }
    .kind { font-size: 0.8rem; color: var(--p-text-muted-color); }
    blockquote { margin: 0.25rem 0 0; padding-left: 0.6rem; border-left: 3px solid var(--p-primary-color); }
    p { margin: 0.25rem 0 0; white-space: pre-wrap; }
  `],
})
export class ReaderNotesComponent {
  private readonly notebook = inject(NotebookService);
  readonly bookId = input.required<number>();

  private readonly none: NotebookEntry[] = [];

  readonly entries = toSignal(
    toObservable(this.bookId).pipe(
      switchMap(id => this.notebook.getNotebookEntries(0, MAX, TYPES, id, '', 'desc').pipe(catchError(() => of(null)))),
      map(page => page?.content ?? this.none),
    ),
    {initialValue: this.none},
  );
}
