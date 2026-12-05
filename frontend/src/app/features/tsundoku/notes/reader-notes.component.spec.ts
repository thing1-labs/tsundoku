import {TestBed} from '@angular/core/testing';
import {provideRouter} from '@angular/router';
import {of, throwError} from 'rxjs';
import {afterEach, describe, expect, it, vi} from 'vitest';

import {getTranslocoModule} from '../../../core/testing/transloco-testing';
import {NotebookService} from '../../notebook/service/notebook.service';
import {ReaderNotesComponent} from './reader-notes.component';

describe('ReaderNotesComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  function create(getNotebookEntries: ReturnType<typeof vi.fn>) {
    TestBed.configureTestingModule({
      imports: [ReaderNotesComponent, getTranslocoModule()],
      providers: [provideRouter([]), {provide: NotebookService, useValue: {getNotebookEntries}}],
    });
    const fixture = TestBed.createComponent(ReaderNotesComponent);
    fixture.componentRef.setInput('bookId', 7);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
    return fixture;
  }

  it('shows what the reader kept in this book', () => {
    const get = vi.fn(() => of({content: [
      {id: 1, type: 'NOTE', bookId: 7, bookTitle: 'Alice', text: 'Down the', note: 'Good start', createdAt: '2026-12-01T10:00:00Z'},
    ], page: {totalElements: 1, totalPages: 1, number: 0, size: 100}}));
    const el = create(get).nativeElement as HTMLElement;
    expect(get).toHaveBeenCalledWith(0, 100, expect.arrayContaining(['NOTE']), 7, '', 'desc');
    expect(el.textContent).toContain('Good start');
    expect(el.querySelector('a')?.getAttribute('href')).toBe('/notebook');
  });

  it('shows nothing when there is nothing or it cannot be loaded', () => {
    const el = create(vi.fn(() => throwError(() => new Error('x')))).nativeElement as HTMLElement;
    expect(el.querySelector('section')).toBeNull();
  });
});
