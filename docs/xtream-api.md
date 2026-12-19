# Xtream Codes API: the reference JBOS works from

The "Xtream Codes" API is not formally specified. Every IPTV panel (Xtream UI, XUI.one, and the
many forks) implements roughly the same contract, and each one has its own quirks. This page records
what the JBOS client (`android/core/xtream`) relies on and how it copes with the inconsistencies.

All examples use fake data.

## Base URL and authentication

The user enters a **server URL** (e.g. `http://example-iptv.test:8080`), a **username** and a **password**.
Each request sends the credentials as query parameters (or path segments for streams). There is no
token or session.

`XtreamCredentials.normalizeServerUrl` accepts what people typically paste:

| Input | Normalised |
|---|---|
| `example.test:8080` | `http://example.test:8080` |
| `http://example.test:8080/` | `http://example.test:8080` |
| `http://example.test:8080/player_api.php?username=a&password=b` | `http://example.test:8080` |
| `https://example.test/sub/path/` | `https://example.test/sub/path` |

> Most providers serve plain `http://`. That is why the Android app allows cleartext traffic
> (`res/xml/network_security_config.xml`).

## Account info

```
GET {base}/player_api.php?username={u}&password={p}
```

```json
{
  "user_info": {
    "username": "demo", "password": "demo",
    "auth": 1,
    "status": "Active",
    "exp_date": "1767225600",
    "is_trial": "0",
    "active_cons": "0",
    "created_at": "1700000000",
    "max_connections": "2",
    "allowed_output_formats": ["m3u8", "ts", "rtmp"]
  },
  "server_info": {
    "url": "example-iptv.test", "port": "8080", "https_port": "8443",
    "server_protocol": "http", "timezone": "Europe/London",
    "timestamp_now": 1734600000, "time_now": "2024-12-19 09:20:00"
  }
}
```

The client treats the credentials as invalid when any of these happen:

- HTTP 401 or 403,
- `user_info.auth` is `0`,
- the body is empty or has no `user_info` at all (some panels answer bad logins with `[]` or `{}`).

`status` other than `Active` (e.g. `Expired`, `Banned`, `Disabled`) is reported to the user, not
treated as a parse error. `exp_date` is unix **seconds** as a string, a number, or `null` (unlimited).

## Catalog actions

All are `GET {base}/player_api.php?username={u}&password={p}&action={action}[&extra]`.

| Action | Extra params | Returns |
|---|---|---|
| `get_live_categories` | none | `[{category_id, category_name, parent_id}]` |
| `get_live_streams` | `category_id` (optional) | `[{num, name, stream_id, stream_icon, epg_channel_id, added, category_id, tv_archive, ...}]` |
| `get_vod_categories` | none | same shape as live categories |
| `get_vod_streams` | `category_id` (optional) | `[{num, name, stream_id, stream_icon, rating, added, category_id, container_extension, ...}]` |
| `get_vod_info` | `vod_id` | `{info: {...} \| [], movie_data: {...}}` |
| `get_series_categories` | none | same shape as live categories |
| `get_series` | `category_id` (optional) | `[{series_id, name, cover, plot, cast, genre, releaseDate, rating, last_modified, category_id, ...}]` |
| `get_series_info` | `series_id` | `{info: {...}, seasons: [...], episodes: {"1": [...], "2": [...]}}` |

`get_live_streams` and `get_vod_streams` without a `category_id` return **every** stream. That can be
50k+ entries and tens of MB, so the client parses them as a stream
(`Json.decodeToSequence`), one element at a time, and the sync code writes them to Room in batches.
Memory use stays flat whatever the catalog size.

### `get_vod_info` detail fields (all optional)

`info`: `name`, `o_name`, `movie_image`, `cover_big`, `backdrop_path` (array **or** string),
`plot`/`description`, `cast`/`actors`, `director`, `genre`, `releasedate`/`release_date`,
`duration` (`"01:58:00"`), `duration_secs`, `rating`, `country`, `youtube_trailer`, `tmdb_id`.

`movie_data`: `stream_id`, `name`, `added`, `category_id`, `container_extension`.

### `get_series_info` episodes

```json
"episodes": {
  "1": [{"id": "1001", "episode_num": 1, "title": "Pilot", "container_extension": "mkv", "season": 1,
         "info": {"duration_secs": 2700, "plot": "...", "movie_image": "..."}}]
}
```

Some panels send `episodes` as an **array of arrays** instead of an object keyed by season. The
client accepts both. (Series UI comes in Phase 2; the parsing already exists and is tested.)

## Stream URLs

| Kind | URL |
|---|---|
| Live | `{base}/live/{u}/{p}/{stream_id}.ts` or `.m3u8` (setting; default `.ts`) |
| Movie | `{base}/movie/{u}/{p}/{stream_id}.{container_extension}` |
| Episode | `{base}/series/{u}/{p}/{episode_id}.{container_extension}` |

Username and password are URL-encoded as path segments (`StreamUrlBuilder` uses OkHttp's `HttpUrl`).
Servers often answer with a 302 to a load-balancer host, sometimes switching between http and https,
so the player allows cross-protocol redirects.

## EPG (XMLTV)

```
GET {base}/xmltv.php?username={u}&password={p}
```

Standard XMLTV:

```xml
<tv>
  <channel id="bbc1.uk"><display-name>BBC One</display-name><icon src="..."/></channel>
  <programme start="20241219090000 +0000" stop="20241219100000 +0000" channel="bbc1.uk">
    <title>Morning News</title><desc>...</desc>
  </programme>
</tv>
```

Real feeds are often 50–300 MB. `XmltvParser` is a pull parser (`XmlPullParser`): it emits
channels and programmes through callbacks, so they can be written to Room in batches without ever
holding the document in memory. `programme@channel` matches a live stream's `epg_channel_id`.

## Defensive parsing rules (where providers disagree)

All implemented in `core/xtream/.../internal/JsonExt.kt` and covered by fixture tests:

| Problem seen in the wild | Handling |
|---|---|
| Numbers as strings (`"stream_id": "123"`), or as floats (`"num": 1.0`) | lenient `int()`/`long()`/`double()` accept number or string |
| `""`, `"null"` or `null` for missing values | all read as `null` |
| `rating` as `"7.5"`, `7.5`, `"7,5"`, `""` | lenient double, comma accepted |
| Booleans as `1`, `"1"`, `true`, `"true"` | lenient boolean |
| `info: []` when there is no info | treated as an empty object |
| Lists sent as objects (`{"0": {...}, "1": {...}}`) | values taken in order |
| Top-level error object instead of an array | empty list, or `InvalidCredentials` if it holds `user_info.auth = 0` |
| `category_id` missing but `category_ids: [5]` present | first id used |
| `backdrop_path` as string or array | always a list |
| Entries missing `stream_id`/`name` | skipped, not fatal |
| UTF-8 BOM before the JSON | skipped |
