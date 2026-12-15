#!/usr/bin/env bash
# CelestePad 자동 모드 설치 훅 — 스팀 실행 옵션이 게임 직전에 실행한다.
# 하는 일: (필요하면) Everest 설치 → 대기 중인 모드 zip을 Mods로 이동.
# 어떤 경우에도 0으로 끝나서 게임 실행을 막지 않는다.
Q="$HOME/Storage/Download/CelestePad"
LOG="$Q/hook.log"
mkdir -p "$Q/mods"
exec >>"$LOG" 2>&1
echo "===== $(date '+%F %T') 훅 시작 ====="
status() { echo "$*" > "$Q/status.txt"; echo "[상태] $*"; }

# ── 앱의 "실행 옵션 확인하기": 훅이 돌았다는 표시만 남기고 게임은 켜지 않고 끝낸다 ──
# 10분 넘게 남아 있던 요청(앱이 확인하다 꺼진 경우)은 무시하고 평소처럼 게임을 켠다
if [ -f "$Q/verify.request" ] && [ $(( $(date +%s) - $(stat -c %Y "$Q/verify.request" 2>/dev/null || echo 0) )) -gt 600 ]; then
  rm -f "$Q/verify.request"; echo "오래된 확인 요청 무시"
fi
if [ -f "$Q/verify.request" ]; then
  rm -f "$Q/verify.request"
  date +%s > "$Q/verify.ok"
  echo "실행 옵션 확인 완료 — 게임은 켜지 않고 끝냄"
  # 부모가 실행 옵션의 bash -c(hook.sh를 부른 것)일 때만 끝내서 게임 실행(exec)을 막는다
  if tr '\0' ' ' < "/proc/$PPID/cmdline" 2>/dev/null | grep -q "CelestePad/hook.sh"; then
    echo "===== 훅 끝 (확인 모드) ====="
    kill -TERM "$PPID" 2>/dev/null
  else
    echo "부모 프로세스가 실행 옵션이 아니라서 게임은 그대로 켜짐"
  fi
  exit 0
fi

GAME=""
for d in "$PWD" "$HOME/.local/share/Steam/steamapps/common/Celeste" "$HOME/.steam/steam/steamapps/common/Celeste"; do
  [ -f "$d/Celeste.exe" ] || [ -f "$d/orig/Celeste.exe" ] && { GAME="$d"; break; }
done
[ -z "$GAME" ] && GAME=$(dirname "$(find "$HOME" -maxdepth 9 -name Celeste.exe -path '*steamapps/common/Celeste/*' 2>/dev/null | head -n1)" 2>/dev/null)
if [ -z "$GAME" ] || [ ! -d "$GAME" ]; then status "error: 셀레스트 폴더를 못 찾음"; exit 0; fi
echo "게임 폴더: $GAME"

# ── 지난번 게임 실행에서 생긴 문제 찾기 (메모리 부족 / 충돌 / 의존 모드 없음) → lastrun.txt ──
python3 - "$GAME" "$Q" <<'PY' || true
import os, re, sys, glob
game, q = sys.argv[1], sys.argv[2]
logp = os.path.join(game, "log.txt")
seen_p = os.path.join(q, ".lastrun-checked")
try: mt = str(int(os.path.getmtime(logp)))
except Exception: sys.exit()
try:
    if open(seen_p).read().strip() == mt: sys.exit()   # 이미 본 기록
except Exception: pass
t = open(logp, encoding="utf-8", errors="ignore").read()
codes = []
if re.search(r"OutOfMemory|out of memory", t, re.I): codes.append("oom")
crash = [p for p in [os.path.join(game, "error_log.txt")] + glob.glob(os.path.join(game, "CrashLogs", "*"))
         if os.path.exists(p) and os.path.getmtime(p) >= os.path.getmtime(logp) - 600]
if crash or re.search(r"Unhandled exception|Fatal error|has crashed", t, re.I): codes.append("crash")
if re.search(r"missing dependenc|dependenc[^\n]{0,80}(missing|not (found|loaded|installed))", t, re.I): codes.append("deps")
out = os.path.join(q, "lastrun.txt")
if codes:
    open(out, "w").write("\n".join(codes) + "\n"); print("지난 실행 문제:", ", ".join(codes))
elif os.path.exists(out): os.remove(out)
open(seen_p, "w").write(mt)
PY

shopt -s nullglob
PENDING=("$Q"/mods/*.zip)
WANT_EVEREST=0
[ -f "$Q/everest.request" ] && WANT_EVEREST=1
has_everest() { [ -f "$GAME/Celeste.dll" ] || [ -f "$GAME/Everest.dll" ]; }
if [ ${#PENDING[@]} -gt 0 ] && ! has_everest; then WANT_EVEREST=1; fi

# ── Everest 버전 확인: 새 모드가 지금 Everest보다 높은 버전을 요구하면 최신으로 업데이트 ──
EV_FILE="$GAME/.celestepad-everest-version"
everest_version() {   # 설치된 Everest 버전 (모르면 빈 값)
  python3 - "$GAME" "$EV_FILE" <<'PY'
import os, re, sys
game, evf = sys.argv[1], sys.argv[2]
pat = re.compile(r"\b1\.(\d{4,5})\.(\d+)\b")
def best(text):
    vs = [(1, int(a), int(b)) for a, b in pat.findall(text)]
    return max(vs) if vs else None
v = None
try: v = best(open(evf).read())                      # 이 훅이 설치하며 적어 둔 버전
except Exception: pass
if not v:
    try:                                              # Everest 로그 첫 부분: "Everest: 1.xxxx.0"
        t = open(os.path.join(game, "log.txt"), encoding="utf-8", errors="ignore").read(20000)
        m = re.search(r"Everest[^\n]{0,20}?(1\.\d{4,5}\.\d+)", t)
        if m: v = best(m.group(1))
    except Exception: pass
if v: print(".".join(map(str, v)))
PY
}
required_version() {  # 대기 중인 모드들이 요구하는 Everest 최소 버전 (없으면 빈 값)
  python3 - "$@" <<'PY'
import re, sys, zipfile
need = None
for p in sys.argv[1:]:
    try:
        with zipfile.ZipFile(p) as z:
            n = next((n for n in z.namelist() if n.lower() in ("everest.yaml", "everest.yml")), None)
            if not n: continue
            t = z.read(n).decode("utf-8", "ignore")
    except Exception: continue
    for m in re.finditer(r"Name:\s*['\"]?(?:Everest|EverestCore)['\"]?\s*\n\s*Version:\s*['\"]?(\d+)\.(\d+)\.(\d+)", t):
        v = tuple(int(x) for x in m.groups())
        if need is None or v > need: need = v
if need: print(".".join(map(str, need)))
PY
}
ver_lt() { [ "$1" != "$2" ] && [ "$(printf '%s\n%s\n' "$1" "$2" | sort -V | head -n1)" = "$1" ]; }

EVEREST_MIN=""
if [ ${#PENDING[@]} -gt 0 ]; then
  NEED=$(required_version "${PENDING[@]}")
  if [ $WANT_EVEREST -eq 1 ]; then
    EVEREST_MIN="$NEED"   # 새로 설치할 때도 모드가 요구하는 버전 이상으로
  elif [ -n "$NEED" ]; then
    HAVE=$(everest_version)
    echo "Everest 버전: 설치 ${HAVE:-모름} / 모드가 요구 $NEED"
    if [ -z "$HAVE" ] || ver_lt "$HAVE" "$NEED"; then
      WANT_EVEREST=1; EVEREST_MIN="$NEED"
      echo "Everest가 낮아서 업데이트해요"
    fi
  fi
fi

# ── 모드 켜기/끄기 적용 + 설치된 모드 목록 내보내기 (매번, 빠름) ──
sync_mods() {
  local MODS="$GAME/Mods"; [ -d "$MODS" ] || return 0
  if [ -f "$Q/blacklist.set" ]; then
    { echo "# CelestePad가 관리하는 목록 (여기 적힌 모드는 로드하지 않음)"; grep -v '^[[:space:]]*$' "$Q/blacklist.set"; } > "$MODS/blacklist.txt"
    rm -f "$Q/blacklist.set"; echo "켜기/끄기 적용"
  fi
  python3 - "$MODS" "$Q" <<'PY' || echo "목록 내보내기 실패"
import json, os, re, shutil, sys, zipfile
mods, q = sys.argv[1], sys.argv[2]
cache_p = os.path.join(q, ".modcache.json")
try: cache = json.load(open(cache_p))
except Exception: cache = {}
def parse(text):
    name = re.search(r"^\s*-?\s*Name:\s*['\"]?([^'\"\n#]+)", text, re.M)
    ver = re.search(r"^\s*Version:\s*['\"]?([^'\"\n#]+)", text, re.M)
    deps = []
    m = re.search(r"^(\s*)Dependencies:\s*\n((?:\1\s+.*\n?)*)", text, re.M)
    if m: deps = [d.strip() for d in re.findall(r"Name:\s*['\"]?([^'\"\n#]+)", m.group(2))]
    return (name.group(1).strip() if name else None, ver.group(1).strip() if ver else "", deps)
bl = set()
try:
    for line in open(os.path.join(mods, "blacklist.txt"), encoding="utf-8", errors="ignore"):
        line = line.strip()
        if line and not line.startswith("#"): bl.add(line)
except Exception: pass
found, newcache = [], {}
for f in sorted(os.listdir(mods), key=str.lower):
    p = os.path.join(mods, f)
    if f.startswith((".", "_")) or f in ("Cache",) : continue
    is_zip = f.lower().endswith(".zip") and os.path.isfile(p)
    if not is_zip and not os.path.isdir(p): continue
    st = os.stat(p); key = f"{f}|{st.st_size}|{int(st.st_mtime)}"
    if key in cache: info = cache[key]
    else:
        text = ""
        try:
            if is_zip:
                with zipfile.ZipFile(p) as z:
                    n = next((n for n in z.namelist() if n.lower() in ("everest.yaml", "everest.yml")), None)
                    if n: text = z.read(n).decode("utf-8", "ignore")
            else:
                for n in ("everest.yaml", "everest.yml"):
                    if os.path.exists(os.path.join(p, n)): text = open(os.path.join(p, n), encoding="utf-8", errors="ignore").read(); break
        except Exception: pass
        nm, ver, deps = parse(text) if text else (None, "", [])
        info = {"name": nm or os.path.splitext(f)[0], "version": ver, "deps": deps, "size": st.st_size}
    newcache[key] = info
    found.append((st.st_mtime, f, info))
# 중복 모드 정리: everest.yaml 이름이 같은 게 여러 개면 가장 최근 것만 두고 나머지는 Mods/_old로
groups = {}
for t, f, info in found: groups.setdefault(info["name"].lower(), []).append((t, f, info))
keep = set()
for n, items in groups.items():
    items.sort(key=lambda x: x[0], reverse=True)
    keep.add(items[0][1])
    if n == "everest": keep.update(i[1] for i in items); continue
    for t, f, info in items[1:]:
        try:
            os.makedirs(os.path.join(mods, "_old"), exist_ok=True)
            dst = os.path.join(mods, "_old", f)
            if os.path.isdir(dst): shutil.rmtree(dst)
            elif os.path.exists(dst): os.remove(dst)
            shutil.move(os.path.join(mods, f), dst)
            print(f"중복 모드 치움: {f} (남긴 것: {items[0][1]})")
        except Exception as e:
            keep.add(f); print(f"중복 정리 실패: {f}: {e}")
out = [{"file": f, "enabled": f not in bl, **info} for t, f, info in found if f in keep]
json.dump(newcache, open(cache_p, "w"))
json.dump({"mods": out}, open(os.path.join(q, "mods.json.tmp"), "w"), ensure_ascii=False)
os.replace(os.path.join(q, "mods.json.tmp"), os.path.join(q, "mods.json"))
print(f"모드 목록: {len(out)}개 (꺼짐 {sum(not m['enabled'] for m in out)}개)")
PY
}

if [ ${#PENDING[@]} -eq 0 ] && [ $WANT_EVEREST -eq 0 ]; then
  sync_mods; rm -f "$Q/status.txt"; echo "===== 훅 끝 ====="; exit 0
fi

install_everest() {
  cd "$GAME" || return 1
  mkdir -p Mods
  if [ -n "$EVEREST_MIN" ]; then status "Everest 업데이트 받는 중 (모드가 $EVEREST_MIN 이상 필요)"; else status "Everest 받는 중"; fi
  local URL PICK NEWVER
  # 최신 stable을 고르고, 모드가 요구하는 버전보다 낮으면 그 이상인 최신 빌드(베타 포함)를 고른다
  PICK=$(curl -fsSL "https://api.github.com/repos/EverestAPI/Everest/releases?per_page=60" 2>/dev/null | python3 -c '
import sys, json, re
need = tuple(int(x) for x in sys.argv[1].split(".")) if sys.argv[1] else None
try:
    rel = json.load(sys.stdin)
except Exception:
    sys.exit()
cands = []
for r in rel:
    if r.get("draft"): continue
    m = re.search(r"(\d+)\.(\d+)\.(\d+)", r.get("tag_name", "") + " " + (r.get("name") or ""))
    url = next((a["browser_download_url"] for a in r.get("assets", []) if a.get("name") == "main.zip"), None)
    if not m or not url: continue
    cands.append((tuple(int(x) for x in m.groups()), bool(r.get("prerelease")) or "stable" not in r.get("tag_name", ""), url))
if not cands: sys.exit()
stable = [c for c in cands if not c[1]]
pick = max(stable) if stable else max(cands)
if need and pick[0] < need:
    ok = [c for c in cands if c[0] >= need]
    if ok: pick = max(ok)
print(".".join(map(str, pick[0])) + "\t" + pick[2])' "$EVEREST_MIN")
  URL="${PICK#*$'\t'}"; NEWVER="${PICK%%$'\t'*}"
  [ -z "$PICK" ] && { URL="https://github.com/EverestAPI/Everest/releases/download/stable-1.6771.0/main.zip"; NEWVER="1.6771.0"; }
  if [ -n "$EVEREST_MIN" ] && ver_lt "$NEWVER" "$EVEREST_MIN"; then
    status "error: 모드가 Everest $EVEREST_MIN 이상을 요구하는데 받을 수 있는 최신이 $NEWVER 이에요"; return 1
  fi
  echo "Everest $NEWVER: $URL"
  local TMP=/tmp/everest-dd
  rm -rf "$TMP" && mkdir -p "$TMP"
  curl -fsSL --retry 3 -o "$TMP/main.zip" "$URL" || { status "error: Everest 다운로드 실패"; return 1; }
  python3 -c 'import zipfile, sys; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$TMP/main.zip" "$TMP/x" || { status "error: Everest 압축 풀기 실패"; return 1; }
  local SRC="$TMP/x"; [ -d "$TMP/x/main" ] && SRC="$TMP/x/main"
  cp -r "$SRC"/. "$GAME"/ || { status "error: Everest 복사 실패"; return 1; }

  local PROTON
  PROTON=$(find "$HOME" -maxdepth 7 -type f -name proton -path '*Proton*' 2>/dev/null | head -n1)
  [ -n "$PROTON" ] || { status "error: Proton을 못 찾음"; return 1; }

  local RESULT="" LIMIT N=0
  for LIMIT in 0x40000000 0x60000000 0x30000000; do
    N=$((N+1))
    status "Everest 설치 중 ($N/3) — 몇 분 걸려요"
    rm -f miniinstaller-log.txt
    env -u LD_PRELOAD DOTNET_EnableWriteXorExecute=0 DOTNET_GCHeapHardLimit=$LIMIT \
      STEAM_COMPAT_CLIENT_INSTALL_PATH="$HOME/.local/share/Steam" STEAM_COMPAT_DATA_PATH=/tmp/evpfx \
      timeout 900 "$PROTON" run ./MiniInstaller-win64.exe >/dev/null 2>&1
    [ -f miniinstaller-log.txt ] || continue
    if grep -q "AppHostCustomizationUnsupportedOS" miniinstaller-log.txt; then RESULT=apphost; break; fi
    if ! grep -q "Installing Everest failed" miniinstaller-log.txt; then RESULT=full; break; fi
    grep -q "OutOfMemory" miniinstaller-log.txt && continue
    grep -n -i -E "exception|error|fail" miniinstaller-log.txt | head -20
    status "error: Everest 설치기 오류 (hook.log 확인)"; return 1
  done
  [ -n "$RESULT" ] || { status "error: Everest 설치 실패 (hook.log 확인)"; return 1; }

  if [ "$RESULT" = apphost ]; then
    python3 - <<'PY' || { status "error: Celeste.exe 만들기 실패"; return 1; }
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
  fi
  rm -rf "$TMP"
  echo "$NEWVER" > "$EV_FILE"
  echo "Everest $NEWVER 설치 완료 ($RESULT)"
  return 0
}

if [ $WANT_EVEREST -eq 1 ]; then
  if install_everest; then rm -f "$Q/everest.request"; else
    echo "Everest 실패 — 모드는 넣지 않고 게임만 실행"; exit 0
  fi
fi

MODS="$GAME/Mods"; mkdir -p "$MODS/_old"
TOTAL=${#PENDING[@]}; I=0
for z in "${PENDING[@]}"; do
  I=$((I+1)); name=$(basename "$z")
  status "모드 넣는 중 ($I/$TOTAL) $name"
  if ! python3 -c 'import zipfile, sys; zipfile.ZipFile(sys.argv[1]).namelist()' "$z" 2>/dev/null; then
    echo "깨진 zip, 건너뜀: $name"; mv -f "$z" "$z.broken"; continue
  fi
  base=$(echo "$name" | tr 'A-Z' 'a-z' | sed 's/\.zip$//; s/_.*//')
  for old in "$MODS"/*.zip; do
    o=$(basename "$old"); [ "$o" = "$name" ] && continue
    ob=$(echo "$o" | tr 'A-Z' 'a-z' | sed 's/\.zip$//; s/_.*//')
    [ "$ob" = "$base" ] && mv -f "$old" "$MODS/_old/" && echo "옛 버전 치움: $o"
  done
  if cp -f "$z" "$MODS/$name.tmp" && mv -f "$MODS/$name.tmp" "$MODS/$name"; then
    rm -f "$z"; echo "넣음: $name"
  else
    rm -f "$MODS/$name.tmp"; echo "복사 실패: $name"
  fi
done
sync_mods
status "done"
echo "===== 훅 끝 ====="
exit 0
