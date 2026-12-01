# V6.1 central owner API (draft)
Based on deployed portal branch qa/v52-central-handoff-integration-20261201.
Explicit migration ensureV6OriginEpoch adds a sequence-backed generation to the
existing ingress gate; no migration runs at startup. Gate changes advance the
generation, including drain and cancelled drain. Do not reset this sequence
or reuse epochs after a DB restore; invalidate V6 grants and rotate keys.
GET /internal/legacy-ingress with X-Blofy-V6-Owner: 1 is read-only and
requires existing distinct engine hold credentials and explicit
BLOFY_V6_ORIGIN_OWNER_READ=1. Both owner and standby may read the active owner;
neither receives a new upstream permission. Unmigrated, draining and unknown
states fail closed. Existing fence response remains unchanged without header.
Canonical engine IDs are hostbrr and linode. No automatic handoff, deployment,
provider quota, customer IDs or source data changes in this draft.
