#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────
#  셀레스트 모드 올인원 (드로이드덱 Konsole)
#
#  실행 (파일로):   bash ~/Storage/Download/celeste.sh
#  실행 (GitHub):   bash <(curl -sL 주소/celeste.sh)
#  바로 실행:       bash celeste.sh everest | sj | spring | winter | 링크 | folder 폴더이름
#
#  메뉴
#   1) Everest 설치·업데이트
#      (2~6번은 Everest가 없으면 자동으로 먼저 설치해요)
#   2) Strawberry Jam (딸기잼)
#   3) 2020 Spring Collab
#   4) 2021 Winter Collab
#   5) GameBanana 링크로 모드 받기
#   6) 폰 Download 폴더의 zip 넣기
#   7) 셀레스트 실행
# ─────────────────────────────────────────────────────────────
set -u
ok()   { echo "✓ $*"; }
info() { echo "▶ $*"; }
fail() { echo "✗ $*"; return 1; }
ask()  { local a; read -r -p "$1" a </dev/tty; echo "$a"; }

find_game() {
  GAME=""
  for d in "$HOME/.local/share/Steam/steamapps/common/Celeste" "$HOME/.steam/steam/steamapps/common/Celeste"; do
    [ -d "$d" ] && GAME="$d" && break
  done
  [ -z "$GAME" ] && GAME=$(find "$HOME" -maxdepth 9 -type d -path "*steamapps/common/Celeste" 2>/dev/null | head -n1)
  [ -n "$GAME" ] || fail "셀레스트 폴더를 못 찾았어요. Steam에서 셀레스트를 설치하고 한 번 실행해 주세요."
}

has_everest() { [ -f "$GAME/Celeste.dll" ] || [ -f "$GAME/Everest.dll" ]; }

# 모드를 넣기 전에 Everest가 없으면 먼저 설치
ensure_everest() {
  has_everest && return 0
  info "Everest가 없어서 먼저 설치할게요."
  ( install_everest ) || { fail "Everest 설치가 안 돼서 모드 받기를 멈췄어요."; return 1; }
  has_everest || { fail "Everest 설치 후에도 확인이 안 돼요. 화면을 캡처해서 보내 주세요."; return 1; }
  ok "Everest 준비 완료. 이제 모드를 받을게요."
}

launch_game() {
  info "셀레스트 실행..."
  ( steam -applaunch 504230 >/dev/null 2>&1 || xdg-open steam://rungameid/504230 >/dev/null 2>&1 ) &
  disown 2>/dev/null || true
}

# ── 1) Everest ───────────────────────────────────────────────
install_everest() {
  find_game || return 1
  cd "$GAME" || return 1
  [ -f Celeste.exe ] || [ -f orig/Celeste.exe ] || { fail "Celeste.exe가 없어요. Windows판이 아닌 것 같아요."; return 1; }
  mkdir -p Mods

  info "최신 Everest 확인 중..."
  local URL
  URL=$(curl -fsSL https://api.github.com/repos/EverestAPI/Everest/releases/latest 2>/dev/null | python3 -c '
import sys, json
try:
    d = json.load(sys.stdin)
    print(next(a["browser_download_url"] for a in d.get("assets", []) if a["name"] == "main.zip"))
except Exception:
    pass')
  [ -z "$URL" ] && URL="https://github.com/EverestAPI/Everest/releases/download/stable-1.6771.0/main.zip"
  ok "받을 파일: $URL"

  local TMP=/tmp/everest-dd
  rm -rf "$TMP" && mkdir -p "$TMP"
  curl -fL --progress-bar -o "$TMP/main.zip" "$URL" || { fail "Everest 다운로드 실패"; return 1; }
  python3 -c 'import zipfile, sys; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$TMP/main.zip" "$TMP/x" || { fail "압축 풀기 실패"; return 1; }
  local SRC="$TMP/x"; [ -d "$TMP/x/main" ] && SRC="$TMP/x/main"
  cp -r "$SRC"/. "$GAME"/ || { fail "복사 실패"; return 1; }
  ok "Everest 파일을 넣었어요"

  local PROTON
  PROTON=$(find "$HOME" -maxdepth 7 -type f -name proton 2>/dev/null | head -n1)
  [ -n "$PROTON" ] || { fail "Proton을 못 찾았어요. Steam에서 셀레스트를 한 번 실행해 주세요."; return 1; }

  local RESULT="" LIMIT
  for LIMIT in 0x40000000 0x60000000 0x30000000; do
    info "설치기 실행 (메모리 한도 $LIMIT) — 오류 창이 뜨면 OK를 누르세요."
    rm -f miniinstaller-log.txt
    DOTNET_EnableWriteXorExecute=0 DOTNET_GCHeapHardLimit=$LIMIT \
    STEAM_COMPAT_CLIENT_INSTALL_PATH="$HOME/.local/share/Steam" STEAM_COMPAT_DATA_PATH=/tmp/evpfx \
      "$PROTON" run ./MiniInstaller-win64.exe >/dev/null 2>&1
    [ -f miniinstaller-log.txt ] || { info "설치기가 시작하지 못했어요. 다시 시도해요."; continue; }
    if grep -q "AppHostCustomizationUnsupportedOS" miniinstaller-log.txt; then RESULT=apphost; break; fi
    if ! grep -q "Installing Everest failed" miniinstaller-log.txt; then RESULT=full; break; fi
    grep -q "OutOfMemory" miniinstaller-log.txt && { info "메모리 부족, 다시 시도해요."; continue; }
    echo "── 설치기 오류 ──"; grep -n -i -E "exception|error|fail" miniinstaller-log.txt | head -20
    fail "예상하지 못한 오류예요. 화면을 캡처해서 보내 주세요."; return 1
  done
  [ -n "$RESULT" ] || { fail "모든 설정에서 실패했어요."; return 1; }
  ok "변환·패치 완료"

  if [ "$RESULT" = apphost ]; then
    python3 - <<'PY' || { fail "Celeste.exe 만들기 실패"; return 1; }
import os, struct, sys
dll = next((d for d in ("Everest.dll", "Celeste.dll") if os.path.exists(d)), None)
if not dll: sys.exit("게임 dll 없음")
data = open("piton-apphosts/win.x64.exe", "rb").read()
ph = b"c3ab8ff13720e8ad9047dd39466b3c8974e592c2fa383d4a3960714caef0c4f2"
i = data.find(ph)
if i < 0: sys.exit("자리표시 못 찾음")
name = dll.encode()
b = bytearray(data[:i] + name + b"\0" * (len(ph) - len(name)) + data[i + len(ph):])
pe = struct.unpack_from("<I", b, 0x3C)[0]
struct.pack_into("<H", b, pe + 0x5C, 2)
open("Celeste.exe", "wb").write(b)
PY
    ok "Celeste.exe 생성 완료"
  fi
  rm -rf "$TMP"
  echo ""
  echo "════════════════════════════════════════════"
  echo " ✓ Everest 설치 끝!"
  echo " 처음이라면 Steam → 셀레스트 → 속성 → 실행 옵션에 넣으세요:"
  echo ""
  echo " DOTNET_EnableWriteXorExecute=0 DOTNET_GCHeapHardLimit=0x60000000 %command%"
  echo "════════════════════════════════════════════"
}

# ── 2~5) GameBanana 모드 받기 ────────────────────────────────
gb_list() {
  python3 - "$1" <<'PY'
import json, re, sys, urllib.request
mod_id = sys.argv[1]
urls = [
    f"https://gamebanana.com/apiv11/Mod/{mod_id}?_csvProperties=_aFiles",
    f"https://api.gamebanana.com/Core/Item/Data?itemtype=Mod&itemid={mod_id}&fields=Files().aFiles()",
]
def find_files(o):
    out = []
    if isinstance(o, dict):
        if "_sFile" in o and "_sDownloadUrl" in o: out.append(o)
        else:
            for v in o.values(): out += find_files(v)
    elif isinstance(o, list):
        for v in o: out += find_files(v)
    return out
files = []
for u in urls:
    try:
        req = urllib.request.Request(u, headers={"User-Agent": "celeste-sh"})
        files = find_files(json.load(urllib.request.urlopen(req, timeout=30)))
        if files: break
    except Exception as e:
        print(f"# {u} 실패: {e}", file=sys.stderr)
if not files: sys.exit(1)
best = {}
for f in files:
    name = f.get("_sFile", "")
    if not name.lower().endswith(".zip"): continue
    if re.search(r"\bold\b", (f.get("_sDescription") or "").lower()): continue
    base = name.lower().split("_")[0].removesuffix(".zip")
    t = int(f.get("_tsDateAdded") or 0)
    if base not in best or t > best[base][0]:
        best[base] = (t, f["_sDownloadUrl"], name, base)
for t, url, name, base in best.values():
    print(f"{url}\t{name}\t{base}")
PY
}

install_gb() {   # $1 = 모드 번호, $2 = 이름
  find_game || return 1
  ensure_everest || return 1
  local MODS="$GAME/Mods"; mkdir -p "$MODS/_old"
  info "$2 파일 목록 확인 중..."
  local LIST
  LIST=$(gb_list "$1") || { fail "파일 목록을 못 가져왔어요. 화면을 캡처해서 보내 주세요."; return 1; }
  while IFS=$'\t' read -r url name base; do
    [ -z "$url" ] && continue
    for old in "$MODS"/${base}_*.zip "$MODS"/${base}.zip; do
      [ -e "$old" ] || continue
      [ "$(basename "$old")" = "$name" ] && continue
      mv -f "$old" "$MODS/_old/" && echo "  · 옛 버전 치움: $(basename "$old")"
    done
    info "받는 중: $name"
    curl -fL --retry 3 -C - --progress-bar -o "$MODS/$name" "$url" && ok "$name" || echo "✗ $name 실패 — 다시 하면 이어받아요"
  done <<< "$LIST"
  ok "$2 넣기 끝 → 게임에서 Mod Options → 빠진 모드 설치 → 재시작"
}

# ── 6) 폰 폴더의 zip 넣기 ────────────────────────────────────
install_folder() {
  find_game || return 1
  local SRC="$HOME/Storage/Download/$1"
  ls "$SRC"/*.zip >/dev/null 2>&1 || { fail "$SRC 에 zip이 없어요."; return 1; }
  ensure_everest || return 1
  mkdir -p "$GAME/Mods"
  cp -f "$SRC"/*.zip "$GAME/Mods/" && ok "$(ls "$SRC"/*.zip | wc -l)개 넣었어요 → 게임에서 빠진 모드 설치"
}

run() {
  case "$1" in
    1|everest) ( install_everest ) ;;
    2|sj)      ( install_gb 424541 "Strawberry Jam" ) ;;
    3|spring)  ( install_gb 150813 "2020 Spring Collab" ) ;;
    4|winter)  ( install_gb 150789 "2021 Winter Collab" ) ;;
    7|play)    ( find_game && launch_game ) ;;
    *)
      if [[ "$1" =~ gamebanana\.com/mods/([0-9]+) ]] || [[ "$1" =~ ^([0-9]{4,})$ ]]; then
        ( install_gb "${BASH_REMATCH[1]}" "GameBanana 모드 ${BASH_REMATCH[1]}" )
      else
        echo "알 수 없는 선택: $1"
      fi ;;
  esac
}

# 바로 실행 모드
if [ $# -ge 1 ]; then
  if [ "$1" = folder ]; then ( install_folder "${2:-CelesteMods}" ); else run "$1"; fi
  exit 0
fi

# 메뉴
while true; do
  echo ""
  echo "════════ 셀레스트 모드 ════════"
  echo " 1) Everest 설치·업데이트"
  echo " 2) Strawberry Jam (딸기잼)"
  echo " 3) 2020 Spring Collab"
  echo " 4) 2021 Winter Collab"
  echo " 5) GameBanana 링크로 받기"
  echo " 6) 폰 Download 폴더의 zip 넣기"
  echo " 7) 셀레스트 실행"
  echo " 0) 끝내기"
  c=$(ask "번호: ")
  case "$c" in
    0|"") break ;;
    5) run "$(ask "GameBanana 링크: ")" ;;
    6) ( install_folder "$(ask "Download 안의 폴더 이름: ")" ) ;;
    *) run "$c" ;;
  esac
done
