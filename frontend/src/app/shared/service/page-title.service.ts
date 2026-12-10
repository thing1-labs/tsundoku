import {inject, Service} from "@angular/core";
import {Title} from "@angular/platform-browser";
import {Book} from "../../features/book/model/book.model";

@Service()
export class PageTitleService {
    protected titleService = inject(Title)

    private readonly appName = 'Tsundoku'

    setBookPageTitle(book: Book) {
        const title = [
            // TSUNDOKU: the tab starts with the book, not "Library/"; the library name pushed the
            // title out of narrow tabs (hl-67n.103.11).
            book.metadata?.title || book.fileName,
            book.metadata?.seriesName ? `(${book.metadata.seriesName} series)` : false,
            book.metadata?.authors?.length ? `- by ${new Intl.ListFormat('en').format(book.metadata?.authors)}` : false,
            `(${book.primaryFile?.bookType})`
        ].filter(part => part);

        this.setPageTitle(title.join(' '));
    }

    setPageTitle(pageTitle: string) {
        this.titleService.setTitle([pageTitle, this.appName].filter(part => part).join(' - '));
    }
}
