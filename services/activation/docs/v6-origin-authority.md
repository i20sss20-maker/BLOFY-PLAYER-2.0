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

## Gateway viewer integration
The existing authorized licensed shared-live branch has an explicit default-off
single-account V6 pilot. No URL, ID, account, catalog, entitlement or source
quota changes. Register resolved source only at current origin; recheck owner
after registration; send short-lived capability to the other engine privately
through the same streaming proxy. Close gateway ingress before opening media.
Failures never fall back to direct source in this branch. Existing accounts
stay on the old path unless explicitly selected. Not enabled or deployed.
TLS, secret provisioning, real device acceptance and complete V6 testing remain.
