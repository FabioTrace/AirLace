#!/usr/bin/env bash
set -euo pipefail
mkdir -p app/src/main/assets
(
  cd tunnel
  go mod download
  echo 'AirLace · Third-party software'
  echo "ZXing Core 3.5.3 · Apache License 2.0 · https://github.com/zxing/zxing"
  echo 'Android core library desugaring · Apache License 2.0 · https://github.com/google/desugar_jdk_libs'
  echo 'Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0'
  echo 'jsoup 1.24.1 · MIT License · https://jsoup.org/license'
  cat ../docs/licenses/jsoup.txt
  echo 'Go runtime'
  cat "$(go env GOROOT)/LICENSE"
  go list -mod=readonly -m -f '{{if .Dir}}{{.Path}} {{.Dir}}{{end}}' all |
    while read -r module dir; do
      [[ -n "$dir" && "$module" != "linkkeep.local/tunnel" ]] || continue
      echo
      echo "$module"
      for name in LICENSE LICENSE.md LICENSE.txt COPYING NOTICE; do
        if [[ -f "$dir/$name" ]]; then cat "$dir/$name"; fi
      done
    done
) > app/src/main/assets/NOTICE.txt
