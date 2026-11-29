# BLOFY STREAM 56.4 — Railway exit
Status: preparation only; no production change approved by a technical readiness gate yet.
Inventory observed 2026-11-29.

## Baselines
- Activation portal: BLOFY-PLAYER-2.0 @ 47f7e096284125ad0e5bd876fa77c1989b6aae30.
- Catalog API: BLOFY-SOURCES @ 5c79757e41c8484003f90b0692f1300c41c5ae2a.
- Separate migration branches created from these deployed commits, not from unverified main.

## Inventory and dependencies
- Shared Update-Distribution project: 13 services, 3 volumes, 4 buckets. Includes portal, PostgreSQL 18, APK distribution, signed APK edge, payment bridge, AI gateway, content hub, engine control, media relay, and backup/verification services. Do not delete shared resources merely because STREAM moves.
- STREAM project: 5 services, 1 volume (standby recordings). Keep TimeShift disabled; check data retention obligations before removing any volume.
- SOURCES-XTREAM: 1 service and 1 data volume.
- Observed public domains: api.blofyplayer.com, blofyplayer.com, www.blofyplayer.com, connect.blofyplayer.com, connect.blofysat.com, engine.blofyplayer.com, x.blofyplayer.com, y.blofyplayer.com, updates.blofyplayer.com. Inventory remaining domains (including tv.blofyplayer.com) and DNS dependencies before any cutover.
- The existing Xtream edge is a Bun function with a Railway origin embedded in its code; it needs an equivalent independently hosted edge with configurable trusted origin, preserving routes and authorization. Never send credentials to a third-party redirect target.
- PostgreSQL backup listing was unavailable via connector. Scheduled backup containers report successful deployment but logs do not prove a recoverable independent copy. No deletion until independent restoration is demonstrated.

## Ordered cutover gates
1. Run host-preflight.sh on HostBrr and Linode. Verify disk/IO, network capacity, available ports and operating system, then secure SSH/firewall. Do not expose PostgreSQL to the public Internet.
2. Inventory service build roots, secrets by name, storage objects, signing keys, session contracts, scheduled jobs and domain/TLS dependencies. Transfer secrets through authorized private channels only; never put values in GitHub or logs.
3. Restore an encrypted PostgreSQL 18 logical backup and all required object/volume data into isolated targets; reconcile schema, row counts, subscription IDs, expiry, device activation and credential integrity. Test restore and rollback. Establish one authoritative database writer, fenced promotion, and an independent backup destination.
4. Deploy pinned portal, catalog and Xtream edge into a private staging environment, without touching production DNS. Preserve public routes and credentials. Test invalid/expired accounts and signed URL enforcement. Keep independent third-party Xtream/M3U sources separate and prevent SSRF.
5. Send authorized live media directly from HostBrr; use Linode only when healthy and source capacity permits. Confirm signed permits, single source ownership, no duplicate upstream connections, no unbounded queues, and real capacity limits. Keep live TS streaming and HLS compatible with existing clients; no TimeShift.
6. Verify BLOFY CODE / Xtream / M3U parity, VOD byte-range resume, live recovery and supported audio tracks, web Safari/TV and Android. Run controlled >15-minute TS sessions, 150 concurrent authorized viewers, multi-channel tests and 24-hour soak. Record actual stall/TTFF/recovery data. Do not equate HTTP 200 with smooth playback.
7. Switch DNS gradually with a documented rollback path; ensure old/new services cannot both write the database. Monitor active sessions and reconcile data. Keep old services available until acceptance and rollback retention complete.
8. Only after proven independent operation remove STREAM dependencies on Railway. If a shared service is required by PLAYER/store/payment, migrate or isolate it explicitly before any deletion. Never delete the shared project or database wholesale.

## Current blockers
No direct SSH access from this session; external host readiness and restoration not yet verified. Automatic failover was disabled in the last observed production logs. DNS ownership and full dependency graph remain unverified. This branch is not a deployment and contains no credentials.
