# JBOS server (placeholder)

Future Raspberry Pi companion service. Nothing to build here yet.

Planned responsibilities:

- **EPG pre-processing**: download the provider's (often 100 MB+) `xmltv.php` once on the Pi,
  trim it to the channels you actually watch, and serve a small, compressed feed to the TV and phone.
- **Shared rules**: host the category clean-up rules (regex renames, hidden categories, SD/HD/FHD dedupe)
  so the Fire TV app and the PWA show the same tidy catalog.
- **Sync state**: favourites and continue-watching positions shared across devices.
- **Optional stream proxy**: a single upstream connection fanned out on the LAN, for providers with
  `max_connections = 1`.

Stack: undecided (Node/TypeScript or .NET). The Xtream contract it must speak is documented in
[`../docs/xtream-api.md`](../docs/xtream-api.md), and the JSON fixtures under
`android/core/xtream/src/test/resources/fixtures/` can be reused as test data.
