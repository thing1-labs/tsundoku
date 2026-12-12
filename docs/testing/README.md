# How Tsundoku is tested by hand

This folder is the test plan for Tsundoku's screens. It is written so that anyone can run it: a person, or an
AI agent driving a browser. It is published with the code because how the code is checked belongs with it.

## How the plan works

- **Cases, not exploration.** Each case says where to start, which account to use, exactly what to click or type,
  and what the screen must show. Running a case takes no judgement: the screen either shows the expected text or
  it does not.
- **Sections.** The plan is split into sections (`plan/01-…md` and on), each short enough for one sitting. Every
  section starts from a named **start state** (below), so a section never depends on how an earlier one went.
- **One result line per case.** The runner writes `RESULT <case id> | PASS | <what the screen showed>`, or
  `MISMATCH` or `BLOCKED` instead of PASS. The runner does not explain, guess at causes or file bugs.
- **Triage, then bugs.** Every MISMATCH and BLOCKED line goes to triage. The person triaging decides what it is:
  a bug in Tsundoku, a mistake in the plan, or a slip by the runner. Each triage, and what came of it, is kept in
  `runs/` next to the results. Only a triaged MISMATCH becomes a bug report.
- **Where expected results come from.** Each case names its source: `code` (the text is in the app's code or
  translation file), `seen` (an earlier run saw it on screen), or `rule` (a behaviour the project decided on, with
  the decision's ticket). A `code` expectation that has never been seen on screen can itself be wrong; triage
  says so when it is.
- **The app's name.** Screens inherited from Grimmory say "Tsundoku" where their text says "Grimmory": the fork
  swaps the name at load time. The expected text in this plan is what the screen shows.

## Start states

| State | What exists |
|---|---|
| `empty` | A new instance: no users, no libraries. |
| `base` | `owner` (admin); libraries **Books** (folder `/books/library`, about 120 public-domain books) and **Public domain** (folder `/books/public-domain`, empty); `reader` (Books and Public domain, may download); `guest` (Books only, no rights). Nobody is asked to change a password at sign-in. |
| `public-domain` | `base`, plus the **Public domain ebooks** integration added and switched on: library Public domain, sources Project Gutenberg and Wikisource on, Standard Ebooks off, 5 books a day, 2 GB kept free. |

The test instance has no internet apart from Project Gutenberg, Wikisource and Standard Ebooks, so online
metadata (covers and descriptions from the web) is not fetched. That is not a mismatch. The passwords of
`owner`, `reader` and `guest` are given to the runner separately, never in this folder.

The maintainers make these states with scripts kept with their own infrastructure. Anyone else can make them by
hand from the table.

## Case format

```
### LIB-03 · A second library with the same name is refused
Start: base · Account: owner · Source: code (libraryCreator.creator.toast.nameExists*)
1. Steps, numbered, each one action.
Expect: what the screen shows, with exact text in quotes.
```

A case may end with **Check:** — a fact the person triaging confirms afterwards in the database or API (for
example, that no third library exists). The runner does not do these checks.

## Results and triage

- Each run gets a file in `runs/`: `YYYY-MM-DD-<runner>-<section>.md`. It holds the runner's result lines as
  written, then the triage: one row per MISMATCH or BLOCKED, with the verdict (**bug**, **plan**, **runner**,
  **environment**) and what was done (ticket, plan fix, nothing).
- Runs by different runners on the same section are compared case by case in a `runs/YYYY-MM-DD-compare.md`.
- **Runner of record:** Claude Sonnet. A local model runs the plan only as a benchmark, compared against Sonnet's
  results, since its own results are not reliable enough to act on (first run: `runs/2026-12-11-compare.md`).

## Authorship

This way of testing was conceived and specified by Jarod King, who also directs the testing and decides what the
app should do where the plan and the app disagree. The plan was written, and the runs triaged, with Claude
(Anthropic) via Claude Code. Copyright is Jarod King's; the plan is licensed under AGPL-3.0 like the rest.
