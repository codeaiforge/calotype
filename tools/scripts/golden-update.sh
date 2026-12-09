#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Regenerates core/testdata/golden/*.png from the current pipeline. Run only when an
# image change is intended, then review the PNG diff and commit it with the reason.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)/core"
CALOTYPE_UPDATE_GOLDENS=1 cargo test --release -p calotype-cli --test golden -- --nocapture
git status --short testdata/golden
