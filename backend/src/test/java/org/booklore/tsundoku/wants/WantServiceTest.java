package org.booklore.tsundoku.wants;

import org.booklore.config.security.service.AuthenticationService;
import org.booklore.exception.APIException;
import org.booklore.model.dto.BookLoreUser;
import org.booklore.model.dto.HardcoverSyncSettings;
import org.booklore.repository.UserRepository;
import org.booklore.service.hardcover.HardcoverSyncSettingsService;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogCache;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.discovery.LocalBook;
import org.booklore.tsundoku.discovery.LocalLibrary;
import org.booklore.tsundoku.discovery.OwnershipIndex;
import org.booklore.tsundoku.wants.WantEntity.Formats;
import org.booklore.tsundoku.wants.WantEntity.Status;
import org.springframework.dao.DataIntegrityViolationException;
import org.booklore.tsundoku.wants.WantDtos.WantView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WantServiceTest {

    private final Map<Long, WantEntity> rows = new LinkedHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private WantRepository repo;
    private final CatalogService catalog = mock(CatalogService.class);
    private final AuthenticationService auth = mock(AuthenticationService.class);
    private final LocalLibrary local = mock(LocalLibrary.class);
    private final HardcoverSyncSettingsService hcSettings = mock(HardcoverSyncSettingsService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final List<LocalBook> library = new ArrayList<>();
    private WantService service;

    static final BookLoreUser ADMIN = user(1, true);
    static final BookLoreUser FRIEND = user(2, false);
    static final BookLoreUser OTHER_FRIEND = user(3, false);

    static BookLoreUser user(long id, boolean admin) {
        BookLoreUser.UserPermissions p = new BookLoreUser.UserPermissions();
        p.setAdmin(admin);
        return BookLoreUser.builder().id(id).username("u" + id).permissions(p).build();
    }

    static Catalog.Book book(String id, String title) {
        return new Catalog.Book(id, title, null, null, "https://img/" + id, 2023, null, 1, List.of(new Catalog.AuthorRef(null, "Will Wight")),
                List.of(new Catalog.SeriesRef("hardcover:4968", "Cradle", 12f)), false, true, true, List.of(), null);
    }

    private RequestSettings lateJoiners;

    @BeforeEach
    void setUp() {
        repo = mock(WantRepository.class);
        when(repo.save(any())).thenAnswer(i -> {
            WantEntity w = i.getArgument(0);
            if (w.getId() == null) {
                w.setId(ids.incrementAndGet());
                w.setCreatedAt(Instant.now());
            }
            rows.put(w.getId(), w);
            return w;
        });
        when(repo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(rows.get(i.<Long>getArgument(0))));
        when(repo.findByUserIdAndCatalogId(anyLong(), anyString())).thenAnswer(i -> rows.values().stream()
                .filter(w -> w.getUserId().equals(i.getArgument(0)) && w.getCatalogId().equals(i.getArgument(1))).findFirst());
        when(repo.findByCatalogIdAndStatus(anyString(), any())).thenAnswer(i -> rows.values().stream()
                .filter(w -> w.getCatalogId().equals(i.getArgument(0)) && w.getStatus() == i.getArgument(1)).toList());
        lateJoiners = mock(RequestSettings.class);
        when(lateJoiners.approveLateJoiners()).thenReturn(true);
        when(repo.findByCatalogId(anyString())).thenAnswer(i -> rows.values().stream()
                .filter(w -> w.getCatalogId().equals(i.getArgument(0))).toList());
        when(repo.findByCatalogIdIn(anyCollection())).thenAnswer(i -> rows.values().stream()
                .filter(w -> i.<Collection<String>>getArgument(0).contains(w.getCatalogId())).toList());
        when(repo.findAllByOrderByCreatedAtDesc()).thenAnswer(i -> List.copyOf(rows.values()));
        when(repo.findByUserIdOrderByCreatedAtDesc(anyLong())).thenAnswer(i -> rows.values().stream()
                .filter(w -> w.getUserId().equals(i.getArgument(0))).toList());
        doAnswer(i -> rows.remove(i.<WantEntity>getArgument(0).getId())).when(repo).delete(any());

        when(catalog.book(anyString())).thenAnswer(i -> Optional.of(new CatalogCache.Cached<>(
                new Catalog.BookDetail(book(i.getArgument(0), "Waybound"), List.of()), Instant.now(), false, null)));
        when(local.indexForCurrentUser()).thenAnswer(i -> new OwnershipIndex(library));
        service = new WantService(repo, catalog, auth, local, mock(UserRepository.class), hcSettings, new TransactionTemplate(txManager), lateJoiners);
    }

    private void as(BookLoreUser u) {
        when(auth.getAuthenticatedUser()).thenReturn(u);
    }

    @Test
    void approvingSeveralBooksKeepsEachFormatAndTouchesOnlyOpenRequests() {
        as(FRIEND);
        service.want("hardcover:1", Formats.AUDIOBOOK);
        service.want("hardcover:2", Formats.EBOOK);
        service.want("hardcover:3", Formats.ANY);
        assertThatThrownBy(() -> service.approve(Set.of("hardcover:1"))).isInstanceOf(APIException.class);
        as(OTHER_FRIEND);
        service.want("hardcover:1", Formats.EBOOK);
        rows.values().stream().filter(w -> w.getUserId() == 3L).forEach(w -> w.setStatus(Status.DECLINED));

        as(ADMIN);
        assertThat(service.approve(Set.of("hardcover:1", "hardcover:2", "hardcover:9"))).isEqualTo(2);

        assertThat(rows.values()).as("nothing is added to the admin's list").noneMatch(w -> w.getUserId() == 1L);
        assertThat(rows.values()).extracting(WantEntity::getCatalogId, WantEntity::getFormats, WantEntity::getStatus).containsExactlyInAnyOrder(
                tuple("hardcover:1", Formats.AUDIOBOOK, Status.QUEUED), tuple("hardcover:2", Formats.EBOOK, Status.QUEUED),
                tuple("hardcover:3", Formats.ANY, Status.WANTED), tuple("hardcover:1", Formats.EBOOK, Status.DECLINED));
        assertThat(service.approve(Set.of("hardcover:1"))).as("already approved").isZero();
    }

    @Test
    void askingForAnotherFormatOfAnApprovedBookNeedsApprovalAgain() {
        as(FRIEND);
        service.want("hardcover:1", Formats.EBOOK);
        as(ADMIN);
        service.approve(Set.of("hardcover:1"));
        as(FRIEND);
        assertThat(service.want("hardcover:1", Formats.EBOOK).status()).as("the same again").isEqualTo("QUEUED");
        assertThat(service.want("hardcover:1", Formats.BOTH).status()).isEqualTo("WANTED");
        as(ADMIN);
        service.approve(Set.of("hardcover:1"));
        as(FRIEND);
        assertThat(service.want("hardcover:1", Formats.AUDIOBOOK).status()).as("part of both").isEqualTo("QUEUED");
    }

    @Test
    void aSeriesIsWantedOnceAndLeavesOwnedAnsweredAndForeignBooksAlone() {
        List<Catalog.SeriesEntry> entries = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            entries.add(new Catalog.SeriesEntry((float) i, new Catalog.Book("hardcover:" + i, "Cradle " + i, null, null, null, 2020, null, 1,
                    List.of(new Catalog.AuthorRef(null, "Will Wight")), List.of(), false, true, true, List.of(), null)));
        }
        when(catalog.series("hardcover:4968")).thenReturn(Optional.of(new CatalogCache.Cached<>(
                new Catalog.SeriesDetail(null, entries), Instant.now(), false, null)));
        library.add(new LocalBook(7, "Cradle 1", List.of("Will Wight"), null, null, Set.of(), null, Set.of("EBOOK")));
        as(FRIEND);
        service.want("hardcover:2", Formats.EBOOK);

        Set<String> ids = Set.of("hardcover:1", "hardcover:2", "hardcover:3", "hardcover:999");
        List<WantView> added = service.wantSeries("hardcover:4968", ids, Formats.ANY);

        assertThat(added).extracting(WantView::catalogId).containsExactly("hardcover:3");
        assertThat(service.wantSeries("hardcover:4968", ids, Formats.ANY)).as("nothing left to ask").isEmpty();
        assertThat(service.wantSeries("hardcover:4968", ids, Formats.AUDIOBOOK)).as("the owned ebook is no audiobook")
                .extracting(WantView::catalogId).containsExactly("hardcover:1");
        assertThat(rows.values()).filteredOn(w -> w.getCatalogId().equals("hardcover:2")).singleElement()
                .satisfies(w -> assertThat(w.getFormats()).isEqualTo(Formats.EBOOK));
    }

    @Test
    void aSeriesWantChecksOwnershipWithTheCurrentTitle() { // hl-67n.107.2: the cached entry had D.O.D.O. in Russian
        List<Catalog.AuthorRef> authors = List.of(new Catalog.AuthorRef(null, "Neal Stephenson"), new Catalog.AuthorRef(null, "Nicole Galland"));
        Catalog.Book cached = new Catalog.Book("hardcover:427434", "Взлет и падение ДОДО", null, null, null, 2017, null, 1,
                authors, List.of(new Catalog.SeriesRef("hardcover:1104", "D.O.D.O.", 1f)), false, true, true, List.of(), null);
        Catalog.Book revels = new Catalog.Book("hardcover:469865", "Master of the Revels", null, null, null, 2021, null, 1,
                List.of(new Catalog.AuthorRef(null, "Nicole Galland")), List.of(new Catalog.SeriesRef("hardcover:1104", "D.O.D.O.", 2f)),
                false, true, true, List.of(), null);
        when(catalog.series("hardcover:1104")).thenReturn(Optional.of(new CatalogCache.Cached<>(
                new Catalog.SeriesDetail(null, List.of(new Catalog.SeriesEntry(1f, cached), new Catalog.SeriesEntry(2f, revels))),
                Instant.now(), false, null)));
        when(catalog.booksByHardcoverIds(anyList())).thenReturn(List.of(new Catalog.Book("hardcover:427434",
                "The Rise and Fall of D.O.D.O.", null, null, null, 2017, null, 1, authors, List.of(), false, true, true, List.of(), null)));
        library.add(new LocalBook(382, "The Rise and Fall of D.O.D.O.", List.of("Neal Stephenson", "Nicole Galland"), null, null,
                Set.of(), null, Set.of("EBOOK")));
        as(ADMIN);

        List<WantView> added = service.wantSeries("hardcover:1104", Set.of("hardcover:427434", "hardcover:469865"), Formats.ANY);

        assertThat(added).extracting(WantView::catalogId).containsExactly("hardcover:469865");
        assertThat(added.getFirst().seriesName()).isEqualTo("D.O.D.O.");
    }

    @Test
    void aSeriesWantFallsBackToTheSeriesEntryWhenHardcoverIsDown() {
        Catalog.Book entry = book("hardcover:5", "Cradle 5");
        when(catalog.series("hardcover:4968")).thenReturn(Optional.of(new CatalogCache.Cached<>(
                new Catalog.SeriesDetail(null, List.of(new Catalog.SeriesEntry(5f, entry))), Instant.now(), false, null)));
        when(catalog.booksByHardcoverIds(anyList())).thenThrow(new CatalogUnavailableException(
                CatalogUnavailableException.Reason.NOT_CONFIGURED, "not set up"));
        as(ADMIN);
        assertThat(service.wantSeries("hardcover:4968", Set.of("hardcover:5"), Formats.ANY)).extracting(WantView::title)
                .containsExactly("Cradle 5");
    }

    @Test
    void aFriendsWantIsAnOpenRequestWithASnapshotOfTheBook() {
        as(FRIEND);
        var view = service.want("hardcover:606526", Formats.AUDIOBOOK);
        assertThat(view.status()).isEqualTo("WANTED");
        assertThat(view.title()).isEqualTo("Waybound");
        assertThat(view.authors()).containsExactly("Will Wight");
        assertThat(view.seriesPosition()).isEqualTo(12f);
        assertThat(view.formats()).isEqualTo("AUDIOBOOK");
        assertThat(service.annotationsFor(ADMIN, List.of("hardcover:606526")).openRequests()).containsEntry("hardcover:606526", 1);
        assertThat(service.annotationsFor(OTHER_FRIEND, List.of("hardcover:606526")).openRequests()).isEmpty();
    }

    @Test
    void onlyAdminsCanGetOrDecline() {
        as(FRIEND);
        assertThatThrownBy(() -> service.get("hardcover:1", Formats.ANY)).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.decline("hardcover:1", null)).isInstanceOf(APIException.class);
        assertThatThrownBy(() -> service.requests()).isInstanceOf(APIException.class);
        assertThat(rows).isEmpty();
    }

    @Test
    void getQueuesTheBookForEveryoneWhoWantsIt() {
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        as(OTHER_FRIEND);
        service.want("hardcover:1", Formats.EBOOK);
        as(ADMIN);
        var mine = service.get("hardcover:1", Formats.ANY);
        assertThat(mine.status()).isEqualTo("QUEUED");
        assertThat(rows.values()).hasSize(3).allSatisfy(w -> {
            assertThat(w.getStatus()).isEqualTo(Status.QUEUED);
            assertThat(w.getDecidedBy()).isEqualTo(1L);
        });
    }

    @Test
    void declineAnswersOpenRequestsAndAskingAgainReopens() {
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        as(ADMIN);
        service.want("hardcover:1", Formats.ANY);
        assertThat(service.decline("hardcover:1", "Not in English")).isEqualTo(2);
        WantEntity friends = rows.values().stream().filter(w -> w.getUserId() == 2).findFirst().orElseThrow();
        assertThat(friends.getStatus()).isEqualTo(Status.DECLINED);
        assertThat(friends.getNote()).isEqualTo("Not in English");
        as(FRIEND);
        assertThat(service.want("hardcover:1", Formats.ANY).status()).isEqualTo("WANTED");
        assertThat(friends.getNote()).isNull();
    }

    @Test
    void aWantTakesTheCatalogueBooksCurrentTitle() { // hl-67n.107: Hardcover listed D.O.D.O. in Russian for a while
        WantEntity w = WantEntity.builder().userId(1L).catalogId("hardcover:427434").title("Взлет и падение ДОДО")
                .authors("Neal Stephenson; Nicole Galland").releaseYear(2017).status(Status.WANTED).build();
        Catalog.Book now = new Catalog.Book("hardcover:427434", "The Rise and Fall of D.O.D.O.", null, null, null, 2017, null, 1,
                List.of(new Catalog.AuthorRef(null, "Neal Stephenson"), new Catalog.AuthorRef(null, "Nicole Galland")),
                List.of(), false, true, true, List.of(), null);

        assertThat(WantService.takeCurrent(w, now)).isTrue();
        assertThat(w.getTitle()).isEqualTo("The Rise and Fall of D.O.D.O.");
        assertThat(WantService.takeCurrent(w, now)).isFalse();
        assertThat(WantService.takeCurrent(w, null)).isFalse();
    }

    @Test
    void anAdminCanDeclineTheirOwnRequest() { // hl-67n.107.1: Decline used to skip it and report success
        as(ADMIN);
        service.want("hardcover:1", Formats.ANY);
        assertThat(service.decline("hardcover:1", null)).isEqualTo(1);
        assertThat(rows.values()).extracting(WantEntity::getStatus).containsOnly(Status.DECLINED);
        assertThat(service.requests()).extracting(WantDtos.RequestView::status).containsOnly("DECLINED");
    }

    @Test
    void usersCanOnlyRemoveTheirOwnEntriesButAdminsAny() {
        as(FRIEND);
        long id = service.want("hardcover:1", Formats.ANY).id();
        as(OTHER_FRIEND);
        assertThatThrownBy(() -> service.remove(id)).isInstanceOf(APIException.class);
        as(ADMIN);
        service.remove(id);
        assertThat(rows).isEmpty();
    }

    @Test
    void listsMarkBooksThatAreAlreadyInTheLibrary() {
        library.add(new LocalBook(42, "Waybound", List.of("Will Wight"), null, null, Set.of(), null, Set.of("EBOOK")));
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        assertThat(service.mine().getFirst().owned().bookIds()).containsExactly(42L);
    }

    @Test
    void hardcoverImportAddsOnlyNewBooksWeDontHave() {
        library.add(new LocalBook(42, "Owned One", List.of("Will Wight"), null, null, Set.of(), null, Set.of("EBOOK")));
        HardcoverSyncSettings s = new HardcoverSyncSettings();
        s.setHardcoverApiKey("user-key");
        when(hcSettings.getSettingsForUserId(2L)).thenReturn(s);
        when(catalog.wantToRead("user-key")).thenReturn(List.of(book("hardcover:1", "Listed"), book("hardcover:2", "Owned One"),
                book("hardcover:3", "New")));
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        var result = service.importHardcover();
        assertThat(result).isEqualTo(new WantDtos.ImportResult(3, 1, 1, 1));
        assertThat(rows.values()).extracting(WantEntity::getCatalogId).containsExactlyInAnyOrder("hardcover:1", "hardcover:3");
        assertThat(rows.values()).filteredOn(w -> w.getCatalogId().equals("hardcover:3"))
                .extracting(WantEntity::getOrigin).containsExactly(WantEntity.Origin.HARDCOVER);
        assertThat(rows.values()).filteredOn(w -> w.getCatalogId().equals("hardcover:1"))
                .extracting(WantEntity::getStatus).containsExactly(Status.WANTED); // an existing request stays one
    }

    /** Jarod (hl-67n.24, 11-18): an import is wishlist only; Want on an entry makes it a request. */
    @Test
    void importedBooksAreListedNotRequestedUntilTheUserAsks() {
        HardcoverSyncSettings s = new HardcoverSyncSettings();
        s.setHardcoverApiKey("user-key");
        when(hcSettings.getSettingsForUserId(2L)).thenReturn(s);
        when(catalog.wantToRead("user-key")).thenReturn(List.of(book("hardcover:3", "New"), book("hardcover:4", "Other")));
        as(FRIEND);
        service.importHardcover();

        assertThat(service.mine()).extracting(WantView::status).containsOnly("LISTED");
        assertThat(service.annotationsFor(ADMIN, List.of("hardcover:3", "hardcover:4")).openRequests()).isEmpty();
        as(ADMIN);
        assertThat(service.requests()).isEmpty();
        assertThat(service.decline("hardcover:3", null)).isZero(); // nothing to decline: it isn't a request

        as(FRIEND);
        assertThat(service.want("hardcover:3", Formats.EBOOK).status()).isEqualTo("WANTED");
        assertThat(service.annotationsFor(ADMIN, List.of("hardcover:3", "hardcover:4")).openRequests())
                .containsExactly(Map.entry("hardcover:3", 1));
        as(ADMIN);
        assertThat(service.requests()).extracting(WantDtos.RequestView::catalogId).containsExactly("hardcover:3");
    }

    // ---- Hardcover is never called while a database transaction is open (hl-67n.24) ----

    @Test
    void aNewWantLooksTheBookUpBeforeTheTransactionOpens() {
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        InOrder order = inOrder(catalog, txManager);
        order.verify(catalog).book("hardcover:1");
        order.verify(txManager).getTransaction(any());
        order.verify(txManager).commit(any());
    }

    @Test
    void changingAnExistingWantDoesNotAskTheCatalogueAgain() {
        as(FRIEND);
        service.want("hardcover:1", Formats.ANY);
        clearInvocations(catalog);
        service.want("hardcover:1", Formats.EBOOK);
        verify(catalog, never()).book(anyString());
    }

    @Test
    void queueingLooksTheBookUpBeforeTheTransactionOpens() {
        as(ADMIN);
        service.get("hardcover:1", Formats.ANY);
        InOrder order = inOrder(catalog, txManager);
        order.verify(catalog).book("hardcover:1");
        order.verify(txManager).getTransaction(any());
    }

    @Test
    void theShelfIsReadBeforeTheImportTransactionOpens() {
        HardcoverSyncSettings s = new HardcoverSyncSettings();
        s.setHardcoverApiKey("user-key");
        when(hcSettings.getSettingsForUserId(2L)).thenReturn(s);
        when(catalog.wantToRead("user-key")).thenReturn(List.of(book("hardcover:3", "New")));
        as(FRIEND);
        service.importHardcover();
        InOrder order = inOrder(catalog, txManager);
        order.verify(catalog).wantToRead("user-key");
        order.verify(txManager).getTransaction(any());
    }

    // ---- two clicks at the same instant (hl-67n.24 item 10) ----

    /** The next insert of a new entry loses to a concurrent click that inserted the same entry. */
    private void concurrentClickWinsTheNextInsert() {
        // doAnswer form: when(repo.save(...)) would call the general save stub with a null entity
        doAnswer(i -> {
            WantEntity mine = i.getArgument(0);
            WantEntity theirs = WantEntity.builder().id(ids.incrementAndGet()).userId(mine.getUserId()).catalogId(mine.getCatalogId())
                    .title(mine.getTitle()).formats(Formats.ANY).status(Status.WANTED).origin(WantEntity.Origin.MANUAL)
                    .createdAt(Instant.now()).build();
            rows.put(theirs.getId(), theirs);
            throw new DataIntegrityViolationException("Duplicate entry for key 'uk_want_user_book'");
        }).when(repo).save(argThat((WantEntity w) -> w != null && w.getId() == null));
    }

    @Test
    void theSecondOfTwoSimultaneousWantClicksSucceedsOnTheSameEntry() {
        as(FRIEND);
        concurrentClickWinsTheNextInsert();

        WantView v = service.want("hardcover:1", Formats.EBOOK);

        assertThat(rows.values()).filteredOn(w -> w.getCatalogId().equals("hardcover:1")).singleElement()
                .satisfies(w -> assertThat(w.getFormats()).isEqualTo(Formats.EBOOK));
        assertThat(v.formats()).isEqualTo("EBOOK");
    }

    @Test
    void theSecondOfTwoSimultaneousQueueClicksSucceedsToo() {
        as(ADMIN);
        concurrentClickWinsTheNextInsert();

        WantView v = service.get("hardcover:1", Formats.ANY);

        assertThat(v.status()).isEqualTo("QUEUED");
        assertThat(rows.values()).filteredOn(w -> w.getCatalogId().equals("hardcover:1")).hasSize(1);
    }

    // ---- late joiners (hl-67n.44) -------------------------------------------------------------

    @Test
    void someoneAskingForAnAlreadyApprovedBookIsApprovedToo() {
        as(ADMIN);
        service.get("hardcover:1", Formats.EBOOK);
        as(FRIEND);
        var view = service.want("hardcover:1", Formats.EBOOK);
        assertThat(view.status()).isEqualTo("QUEUED");
        assertThat(service.want("hardcover:1", Formats.ANY).status()).isEqualTo("QUEUED");
    }

    @Test
    void aFormatTheApprovalDoesNotCoverStillWaitsForAnAdmin() {
        as(ADMIN);
        service.get("hardcover:1", Formats.EBOOK);
        as(FRIEND);
        assertThat(service.want("hardcover:1", Formats.AUDIOBOOK).status()).isEqualTo("WANTED");
    }

    @Test
    void withLateJoinersOffEveryRequestWaitsForAnAdmin() {
        when(lateJoiners.approveLateJoiners()).thenReturn(false);
        as(ADMIN);
        service.get("hardcover:1", Formats.ANY);
        as(FRIEND);
        assertThat(service.want("hardcover:1", Formats.ANY).status()).isEqualTo("WANTED");
    }

    @Test
    void anApprovalForAnyFormatCoversOnlyThoseWhoTakeAnyFormat() {
        assertThat(WantService.covers(Formats.ANY, Formats.ANY)).isTrue();
        assertThat(WantService.covers(Formats.EBOOK, Formats.ANY)).isTrue();
        assertThat(WantService.covers(Formats.ANY, Formats.EBOOK)).isFalse();
        assertThat(WantService.covers(Formats.AUDIOBOOK, Formats.AUDIOBOOK)).isTrue();
    }
}
