#!/data/data/com.termux/files/usr/bin/bash
set -eo pipefail
cd "$(dirname "$0")"

REPO_NAME="${1:-rXLauncher}"
CUSTOM_MSG="${2:-}"

echo "=== rXLauncher Auto Push & Auto Bump Versi ==="

# 1. Pastikan git & gh terpasang
for pkg in git gh; do
  if ! command -v "$pkg" >/dev/null 2>&1; then
    echo "Memasang $pkg..."
    pkg install -y "$pkg"
  fi
done

# 2. Login GitHub 1x lewat browser
if ! gh auth status >/dev/null 2>&1; then
  echo ""
  echo "Belum login GitHub. Ikuti instruksi 1x ini:"
  echo "Pilih: Set up gh as your Git credential helper (recommended)"
  echo "Salin kode 8 huruf -> Enter -> Paste di browser."
  echo ""
  gh auth login --hostname github.com --git-protocol https --web
fi

# 3. Git identity otomatis
if ! git config user.name >/dev/null 2>&1 || [ -z "$(git config user.name)" ]; then
  GH_USER="$(gh api user --jq '.login')"
  git config --global user.name "$GH_USER"
  git config --global user.email "${GH_USER}@users.noreply.github.com"
fi

# 4. Init git lokal bila belum ada
if [ ! -d ".git" ]; then
  git init -b main
fi

gh auth setup-git

# 5. Buat / hubungkan repo GitHub otomatis
if ! git remote get-url origin >/dev/null 2>&1; then
  echo "Menyiapkan repositori GitHub: $REPO_NAME ..."
  if gh repo view "$REPO_NAME" >/dev/null 2>&1; then
    REMOTE_URL="$(gh repo view "$REPO_NAME" --json url --jq '.url').git"
    git remote add origin "$REMOTE_URL"
  else
    gh repo create "$REPO_NAME" --private --source=. --remote=origin
  fi
fi

GH_OWNER="$(gh api user --jq '.login')"
sed -i "s|<string name=\"update_repo\">[^<]*</string>|<string name=\"update_repo\">${GH_OWNER}/${REPO_NAME}</string>|" app/src/main/res/values/strings.xml

# 6. Auto-bump versi setiap kali ada perubahan yang akan di-push
git add -A
if git diff --cached --quiet && [ -f "version.properties" ]; then
  echo "Tidak ada perubahan source baru. Untuk memaksa bump & build, tambahkan pesan: bash push.sh $REPO_NAME \"rebuild\""
  if [ -z "$CUSTOM_MSG" ]; then
    exit 0
  fi
fi

VER_FILE="version.properties"
if [ ! -f "$VER_FILE" ]; then
  printf "VERSION_CODE=1\nVERSION_NAME=1.0.0\n" > "$VER_FILE"
fi
source "$VER_FILE"
NEW_CODE=$((VERSION_CODE + 1))
IFS='.' read -r MAJ MIN PAT <<< "$VERSION_NAME"
MAJ="${MAJ:-1}"; MIN="${MIN:-0}"; PAT="${PAT:-0}"
NEW_NAME="${MAJ}.${MIN}.$((PAT + 1))"

cat > "$VER_FILE" << VEOF
VERSION_CODE=$NEW_CODE
VERSION_NAME=$NEW_NAME
VEOF

MSG="${CUSTOM_MSG:-rXLauncher v${NEW_NAME} (build ${NEW_CODE})}"
git add -A
git commit -m "$MSG"
git push -u origin main

REPO_URL="$(gh repo view --json url --jq '.url')"
echo ""
echo "BERHASIL PUSH: v${NEW_NAME} (build ${NEW_CODE})"
echo "Cek hasil compile APK di:"
echo "${REPO_URL}/actions"
