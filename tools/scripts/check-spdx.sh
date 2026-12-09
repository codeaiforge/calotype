#!/usr/bin/env bash
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# Fails if a tracked source file lacks the SPDX header its licence area requires.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

fail=0
check() { # <expected-id> <files...>
  local id=$1; shift
  for f in "$@"; do
    head -n 5 "$f" | grep -q "SPDX-License-Identifier: $id" || { echo "missing SPDX ($id): $f"; fail=1; }
  done
}

mapfile -t rust < <(git ls-files -- 'core/*.rs' 'core/*.toml')
mapfile -t kotlin < <(git ls-files -- '*.kt' '*.kts' ':!core/**')
mapfile -t other < <(git ls-files -- '*.sh' '*.rs' '*.glsl' '*.agsl' '*.wgsl' ':!core/**')
mapfile -t core_shaders < <(git ls-files -- 'core/*.wgsl')

check 'Apache-2.0' "${rust[@]}" "${core_shaders[@]}"
check 'LicenseRef-CodeAIForge-Proprietary' "${kotlin[@]}" "${other[@]}"

[ "$fail" = 0 ] && echo "SPDX headers OK"
exit "$fail"
