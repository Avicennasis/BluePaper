# Changelog

All notable changes to `BluePaper` will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed
- Renovate: hold Kotlin below 2.5.0 (CodeQL's Kotlin extractor rejects 2.5.0). The old hold rule matched by source URL, which the Kotlin Gradle plugins don't carry, so it never applied; it now matches by package name.

### Added
- Initial project scaffolding.
