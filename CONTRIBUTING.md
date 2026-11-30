# Contributing to Tsundoku

Thanks for looking. Tsundoku is a small fork of [Grimmory](https://github.com/grimmory-tools/grimmory)
run by one person, so contributions work a little differently from a large project.

## Before you start
- **Problems with something Tsundoku adds** (the catalog of books you don't have yet, wants,
  authors and series): open an issue here.
- **Problems that also happen in Grimmory** (the library, readers, OPDS, Kobo sync and so on):
  please report them to [Grimmory](https://github.com/grimmory-tools/grimmory/issues). Fixes there
  reach Tsundoku with the next merge from upstream.
- **Security problems:** see [SECURITY.md](SECURITY.md); please don't open a public issue.
- **Ideas:** open an issue and describe what you want to do, not just how. Please ask before
  starting on a large change, so your work isn't wasted on something that won't fit.

## Pull requests
- One change per pull request, linked to its issue.
- Fork code lives in its own packages (`backend/src/main/java/org/booklore/tsundoku/`,
  `frontend/src/app/features/tsundoku/`). A change to a file inherited from Grimmory needs a
  comment at the change starting `TSUNDOKU:` that says why; it keeps upstream merges manageable.
- Tests come with the change. The rules and commands are in [CLAUDE.md](CLAUDE.md) (notes for anyone
  working on the code, human or AI) and [DEVELOPMENT.md](DEVELOPMENT.md).
- The checks must pass before a pull request is merged.

## Translations
Tsundoku's own strings exist in English only for now. Translations of inherited strings belong
with [Grimmory's translation project](https://github.com/grimmory-tools/grimmory).

## Using AI
Allowed, and Tsundoku itself is written with AI help (see [AI_POLICY.md](AI_POLICY.md)). You are
responsible for what you submit: understand it, test it, and say which tool you used.

## Licence
By contributing you agree that your contribution is licensed under AGPL-3.0, like the rest of
the project.
