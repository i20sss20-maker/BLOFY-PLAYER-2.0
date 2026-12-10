# BLOFY ZERO COST — provider acceptance policy
Reviewed 2026-12-10. Applies to new native IPVIO integration, not changes to existing production services.

## Owner-approved existing rating integrations
- IMDb and TMDB remain the primary title rating sources. Owner subsequently approved TVmaze as a separately labelled supplemental series/episode source. Reuse the existing BLOFY server integrations; do not buy new licenses or create new paid accounts. Owner confirms existing arrangements; verify their scope before distribution, without changing production.
- TMDB is also the preferred existing source for artwork, collections, seasons, episode information, series status, broadcast dates when provided, cast and production facts.
- Wikidata is the selected source for awards and verifiable facts. Do not invent editorial trivia.

## Eligible within documented scope
- Wikidata structured data CC0: https://www.wikidata.org/wiki/Wikidata:Licensing
- TVmaze approved as supplemental public series data, episode ratings and images: https://www.tvmaze.com/api — CC BY-SA, explicit attribution and separate source-labelled fields. No personal API key, paid upgrade or sharing personal watch history. Central gateway deployment and compliance verification required before enabling live responses.
- Trakt Standard: https://developer.trakt.tv/docs/api-use-policy — optional user-authorized watch synchronization, comply with branding, usage and catalog restrictions, no Premium.
- KinoCheck: https://api.kinocheck.com/ — free documented official promotional material access, obey playback and asset rights and quota; no paid upgrade.
- Local features and existing authorized catalog: no new API costs. Preserve applicable open-source notices and source obligations.

## Block until documented zero-additional-cost commercial authorization
- New TMDB general developer API registrations (existing approved BLOFY integration is retained): https://developer.themoviedb.org/docs/faq
- New IMDb free-data integrations (existing approved BLOFY integration is retained): https://help.imdb.com/article/imdb/general-information/can-i-use-imdb-data-in-my-software/G5JTRESSHJBBHTGX
- OMDb as an additional rating source is not selected; non-commercial terms: https://www.omdbapi.com/legal.htm
- Rotten Tomatoes and Metacritic: no independent permission inferred from another API.
- OpenSubtitles: no paid plans; verify free commercial usage, quotas and subtitle rights before enabling.
- AI/translation: only an existing authorized zero-incremental-cost deployment; no new paid keys or billing fallback.
- TheIntroDB: verify terms for commercial distribution; use client-side v4, not server proxy; v2/v3 removal announced for 2027-01-18. https://theintrodb.org/docs
- Studio logos and posters: independent asset/trademark rights, not granted by availability online.

## Release gates
No purchases, no credit-card-required trials, no automatic paid upgrades, no quota evasion. A free key alone is not authorization. Retain already approved existing integrations only after verifying scope and zero additional charges. Unknown providers default off; use local/authorized data or omit fields rather than fabricate. Do not confuse software license with metadata or content rights. Check server provider configuration and existing client API calls as well as new native adapters before release. This document is not proof of an account-specific license or a completed runtime audit. No build requested.
