

# ICSx⁵ – "Convert To TZ" fork

This is a fork of [bitfireAT/icsx5](https://github.com/bitfireAT/icsx5) that adds a per-subscription
**Convert To TZ** setting.

## Why this fork exists

Shared iCalendar feeds (for example Outlook/Exchange published calendars) often contain events that
were created in many different time zones – each event carries its own `TZID`. Android calendar
apps then show those events relative to the device time zone, and feeds from Outlook use Windows
zone names with embedded `VTIMEZONE` rules that may be outdated. The result is confusing times,
especially for regions whose rules recently changed: British Columbia (e.g. Vancouver) stopped
switching clocks in 2026 and stays on UTC−07:00 permanently since 2026‑03‑09, but many feeds and
devices still apply Pacific Standard Time (UTC−08:00) in winter.

## What it does

* The **Add subscription** (and **Edit subscription**) screen has an optional **Convert To TZ**
  drop-down with a searchable list of all canonical IANA time zones.
* If a zone is selected, every timed event of that subscription is converted so the calendar shows
  it at the **wall-clock time of the selected zone**, no matter which zone the event was created in
  and no matter which zone the device is set to (e.g. device on Mountain time, calendar showing
  Vancouver time).
  * Source times are resolved with IANA rules. Windows zone names (`Pacific Standard Time`,
    `British Columbia Standard Time`, …) are mapped to IANA zones with the Unicode CLDR
    `windowsZones.xml` table, so outdated embedded `VTIMEZONE` definitions are not used.
  * Recurring events are expanded into single events (90 days back, 400 days ahead), so DST
    differences between source, target and device zones are handled per occurrence. Modified and
    cancelled occurrences are respected.
  * All-day events are not changed.
  * When the device time zone changes, converted subscriptions are re-synchronized automatically.
  * Because the stored times are shifted for display, reminders fire at the displayed
    (target-zone) wall-clock time.
* Leaving the field at **None** keeps the original ICSx⁵ behaviour.

## Time zone data source

The time zone list and rules are **not** taken from the device (whose tz data is often years old).
Every build downloads the latest release of the [IANA Time Zone Database](https://www.iana.org/time-zones)
(`https://data.iana.org/time-zones/tzdata-latest.tar.gz`, updated several times a year) and the
[Unicode CLDR](https://github.com/unicode-org/cldr) Windows→IANA mapping, compiles them with
[ThreeTen Backport](https://www.threeten.org/threetenbp/) and bundles them in the app. The bundled
IANA version is shown below the drop-down (e.g. `2026f`). To pick up new tz rules, simply create a
new release.

## Releases

Releases are built and signed by GitHub Actions (`.github/workflows/release.yml`) when a `v*` tag is
pushed, and the APK is attached to the [GitHub release](https://github.com/sudipmandal/icsx5/releases).
The fork keeps the application ID `at.bitfire.icsdroid`, so it replaces (and cannot be installed
side by side with) the official ICSx⁵ app; uninstall the official app first, because the signing key
differs.

---

[![Tests](https://github.com/bitfireAT/icsx5/actions/workflows/test-dev.yml/badge.svg)](https://github.com/bitfireAT/icsx5/actions/workflows/test-dev.yml)
[![License](https://img.shields.io/github/license/bitfireAT/icsx5)](https://github.com/bitfireAT/icsx5/blob/main/LICENSE)
[![F-Droid](https://img.shields.io/f-droid/v/at.bitfire.icsdroid)](https://f-droid.org/packages/at.bitfire.icsdroid/)


ICSx⁵
========

ICSx⁵ is an Android app to subscribe to remote Webcal feeds / iCalendar files (like
time tables of your school/university or event files of your sports team).

Please see the [ICSx⁵ Web site](https://icsx5.bitfire.at) for comprehensive information about ICSx⁵.

News and updates: [@davx5app@fosstodon.org](https://fosstodon.org/@davx5app)

Help, discussion, ideas, bug reports: [ICSx⁵ discussions](https://github.com/bitfireAT/icsx5/discussions)


Contributions
=======

We're happy about contributions! Just send a pull request for small changes or in case
of bigger changes, please let us know in the discussions before.

## Translations
ICSx⁵ is available [on Transifex](https://explore.transifex.com/bitfireAT/icsx5/). There you can propose
changes to the translations, or create new ones. Feel free to suggest new languages, people will
love it.



License 
=======

ICSx⁵ is licensed under the [GPLv3 License](LICENSE).

Copyright © Ricki Hirner ([bitfire web engineering GmbH](https://www.bitfire.at)) and [contributors](https://github.com/bitfireAT/icsx5/graphs/contributors).

This program comes with ABSOLUTELY NO WARRANTY. This is free software, and you are welcome
to redistribute it under the conditions of the [GNU GPL v3](https://www.gnu.org/licenses/gpl-3.0.html).

