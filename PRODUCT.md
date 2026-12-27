# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Kotlin, Jetpack Compose, Material 3, Android Glance widgets, WorkManager, and DataStore Preferences. The app targets Android API 26 or newer.

## Users

Filipino NBA fans who want to check the live score or next game of their favorite NBA team at a glance on their homescreen.

## Product Purpose

COURTSIDE gives an NBA fan a fast, team-specific view of the current live score, recent final score, or next scheduled game, with a matching Android home-screen widget.

## Positioning

COURTSIDE is centered on one chosen NBA team and a homescreen-first glance experience rather than a general league feed. The app and widget share team selection and display preferences.

## Operating Context

- Primary usage is on an Android phone, including an app preview and an Android home-screen widget.
- The app supports Philippine Time (PHT) for schedule-cutoff behavior.
- NBA data is fetched from ESPN score, schedule, standings, and summary endpoints.
- The app maintains local preferences and periodic or event-triggered refreshes.

## Capabilities and Constraints

- Select any of the 30 NBA teams, with search and conference filtering.
- Show a live game, recent final score, next scheduled game, or a connection/data error.
- Configure a team, theme preset, glass intensity, schedule cutoff time, and whether to keep a final score after cutoff.
- Pin or refresh a home-screen widget where supported.
- Use live standings and best-performer details when available.
- Preserve known game data or standings as cache when a refresh fails where the implementation provides cached values.

Open decision: A verified launch audience or market beyond the confirmed Filipino NBA fan use is not established.

## Brand Commitments

- Product name: COURTSIDE
- Widget name: `COURTSIDE • NBA SCORES`
- Existing visual identity uses NBA/team-led color, condensed display typography, and glass-style surfaces.

## Evidence on Hand

- Jetpack Compose UI: `app/src/main/java/com/stephen/heatcentral/ui/HeatCentralScreen.kt`
- Widget implementation and synchronization: `app/src/main/java/com/stephen/heatcentral/widget/`
- Team, game, and schedule data models: `app/src/main/java/com/stephen/heatcentral/data/`
- App and widget manifest: `app/src/main/AndroidManifest.xml`
- Unit tests: `app/src/test/`

No testimonials, press, benchmarks, or external market evidence are recorded in the repository.

## Product Principles

- Surface the chosen team's most relevant game state before broader league browsing.
- Keep live, final, and upcoming information understandable at a glance.
- Make team and style choices persistent across the app and widget.
- Use the homescreen widget as a first-class surface, not only a secondary shortcut.
- Preserve useful existing state and explain refresh or connection failures.

## Accessibility & Inclusion

The app uses Material 3 Compose components, app/widget text, and Android icon content descriptions. Specific assistive-technology validation and visual accessibility acceptance criteria are not yet recorded.
