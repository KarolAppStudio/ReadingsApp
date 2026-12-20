# ReadingsApp Codebase Review & Summary

This document provides a comprehensive summary of the **ReadingsApp** codebase, architecture, core features, and technical implementation.

## Overview

**ReadingsApp** is an Android application designed to help users follow daily Bible readings based on the **Christadelphian Bible Reading Companion** by Robert Roberts. It features multi-language support for several Indian languages alongside English, structured daily reading plans, offline SQLite database integration, parallel reading capabilities, and voice playback controls.

---

## Tech Stack & Architecture

- **UI Framework:** Jetpack Compose with Material 3 design principles, custom themes, and adaptive layouts (`AppTheme`, `AdaptiveLayout`, `EInkComponents`).
- **Architecture Pattern:** MVVM (Model-View-ViewModel) with Kotlin Coroutines and StateFlow.
- **Local Storage & Databases:**
  - **Room Database / SQLite:** Pre-populated asset databases (`bibles.db` and `readingplan.db`) managed via Room DAOs (`BibleDao`, `ReadingPlanDao`).
- **Audio & Accessibility:** Android TTS / Voice Manager (`AndroidVoiceManager`, `VoicePlaybackService`, `VoiceViewModel`) for text-to-speech reading playback.
- **Localization:** Robust multi-language support (`Localization.kt`) covering English, Hindi, Bengali, Tamil, Malayalam, Telugu, Kannada, and Mizo.

---

## Core Modules & Features

### 1. Home & Daily Reading (`HomeScreen.kt`, `ReadingViewModel.kt`)
- Displays the daily scheduled reading portions (Three daily portions following the Robert Roberts schedule).
- Tracks reading progress and completion status.
- Quick navigation to reader screens and audio controls.

### 2. Bible Reader & Navigation (`BibleReaderScreen.kt`, `BibleSelectionScreen.kt`, `ParallelReadingScreen.kt`)
- Full-featured Bible text reader with font customization and chapter selection.
- **Parallel Reading Mode (`ParallelReadingScreen.kt`):** Allows viewing multiple Bible translations side-by-side or concurrently.
- **Database Layer (`BibleDatabase.kt`, `BibleDao.kt`):** Efficient querying of scripture text from `bibles.db`.

### 3. Reading Plans (`ReadingPlanScreen.kt`, `ReadingPlanDatabase.kt`)
- Structured yearly/daily schedule implementation backed by `readingplan.db`.
- Allows users to track their progress through the Old and New Testaments.

### 4. Voice & Audio Playback (`AndroidVoiceManager.kt`, `VoicePlaybackService.kt`)
- Text-to-speech engine wrapper and foreground service (`VoicePlaybackService`) for reading chapters aloud.
- Playback controls (`VoiceControls.kt`, `VoiceViewModel.kt`) for play, pause, stop, and speed adjustments.

### 5. Multi-Language Support (`Localization.kt`)
- Supports English (ASV 1901), Bengali (William Carey's 19th-century translation), Tamil (Old Version), Malayalam (IRV-2019), Telugu (IRV-2019), Kannada (IRV-2019), Hindi, and Mizo (1959).

### 6. Settings & Updates (`SettingsScreen.kt`, `AppUpdateManager.kt`)
- App preference management (theme, font size, language settings, backup rules).
- In-app update checker (`AppUpdateManager.kt`) to ensure users stay up to date.

---

## Code Quality & Build Verification

- **Gradle Build:** Successfully compiles and builds (`app:assembleDebug`).
- **Assets:** Pre-populated SQLite databases (`bibles.db`, `readingplan.db`) correctly bundled in `src/main/assets`.
- **Keep Rules:** Configured proguard keep rules (`rules.keep`) for Room entities and database models.

---

*Summary generated as part of the ReadingsApp codebase review.*
