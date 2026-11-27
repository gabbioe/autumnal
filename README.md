# Autumn Forest

A simple Kotlin and Compose Multiplatform project designed to introduce gamified productivity for users experiencing burnout or struggling to stay productive.

## Purpose

The goal of this project is to provide a low-pressure, calming environment paired with light game progression:

- **Task Scheduling:** Users will be able to schedule their own tasks at their own pace.
- **Built-In Tasks:** Predefined daily and starter tasks will be available to help build momentum without decision fatigue.
- **Experience Points & Level-Ups:** Completing scheduled or built-in tasks will reward the user with experience points (XP), unlocking progressive level-ups and milestones over time.

## Current Application

The repository currently includes the interactive pixel-art autumn forest scene built with Kotlin Multiplatform and Compose Multiplatform (`240x135` logical resolution):

- Live local-clock day/night cycle (`MORNING`, `DAY`, `EVENING`, `NIGHT`) with directional lighting and night stars
- Rustling foreground trees, layered static background forest, rocks, bushes, and forest floor
- Distance-scaled falling leaves using the Flyweight pattern (`LeafFlyweightFactory`) and interactive click/drag wind gusts

## Running & Testing

Run the launcher script on macOS:

```bash
./autumn-forest
```

Run tests with Gradle:

```bash
gradle desktopTest
```
