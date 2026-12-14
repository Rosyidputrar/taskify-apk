#!/usr/bin/env bash
# Penjaga baseline ktlint:
# 1) baseline hanya untuk kode PRODUKSI lama — file tes tidak boleh masuk;
# 2) file produksi BARU tidak boleh lahir dengan entri baseline (gerbang "kode baru bersih").
# Tanpa penjaga ini, "regenerate baseline" menjadi tombol hijau untuk pelanggaran baru.
set -euo pipefail

bad=$(grep -rlE '<file name="[^"]*src/(test|androidTest|testFixtures)/' --include=ktlint-baseline.xml . || true)
if [ -n "$bad" ]; then
  echo "::error::Baseline ktlint memuat file tes (harus dikecualikan):"
  echo "$bad"
  exit 1
fi

base="${BASE_REF:-origin/main}"
if git rev-parse --verify -q "$base" >/dev/null; then
  added=$(git diff --name-only --diff-filter=A "$base"...HEAD -- '*.kt' || true)
  offenders=()
  for f in $added; do
    case "$f" in
      */src/main/*) ;;
      *) continue ;;
    esac
    rel="src/main/${f#*/src/main/}"
    if grep -rqF "<file name=\"$rel\">" --include=ktlint-baseline.xml .; then
      offenders+=("$f")
    fi
  done
  if [ ${#offenders[@]} -gt 0 ]; then
    echo "::error::File produksi baru masuk baseline ktlint (jalankan ktlintFormat, jangan regenerate baseline):"
    printf '  %s\n' "${offenders[@]}"
    exit 1
  fi
else
  echo "::warning::Base ref '$base' tidak tersedia; pemeriksaan file baru dilewati."
fi

echo "Baseline ktlint bersih (tanpa file tes, tanpa file baru)."
