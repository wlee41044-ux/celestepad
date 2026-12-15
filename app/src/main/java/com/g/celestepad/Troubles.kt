package com.g.celestepad

/**
 * 문제 해결 안내 목록. 오류 문구(hook.sh의 status, 다운로드 오류)나
 * 지난 게임 실행 기록(lastrun.txt)에서 맞는 항목을 찾아 GuideActivity가 보여 준다.
 */
object Troubles {
    /** 해결 페이지의 바로가기 버튼 */
    enum class Act(val label: String) {
        DROIDDECK("DroidDeck 열기"),
        RELAUNCH("셀레스트 다시 실행"),
        WIFI("Wi-Fi 설정 열기"),
        STORAGE("저장공간 설정 열기"),
        MODS("설치된 모드 관리 열기"),
        CLEAR_PENDING("대기 중인 모드 지우기"),
        EVEREST("Everest 다시 설치 예약"),
        COPY_OPTION("실행 옵션 복사"),
        FILES_PERM("모든 파일 접근 권한 열기"),
        OVERLAY_PERM("다른 앱 위에 표시 권한 열기"),
        SHIZUKU_APP("Shizuku 앱 열기"),
        SHIZUKU_PERM("Shizuku 권한 요청"),
        GAMEBANANA("GameBanana 셀레스트 모드 열기"),
        NOT_STARTED("게임이 안 켜질 때 안내 보기"),
        SETUP("설정 도우미 열기"),
        LOG("설치 기록 보기"),
    }

    class Topic(
        val id: String,
        val title: String,
        val cause: String,
        val steps: List<String>,
        val acts: List<Act>,
        /** 오류 문구에 이 중 하나가 들어 있으면 이 항목 (대소문자 무시) */
        val keys: List<String> = emptyList(),
    )

    val ALL: List<Topic> = listOf(
        Topic(
            "too_many_mods", "모드가 너무 많아 게임이 안 켜지거나 튕겨요",
            "켜 둔 모드가 많거나 큰 모드(딸기잼, 콜랍 등)가 여러 개면 게임이 쓸 수 있는 메모리(실행 옵션의 한도 약 1.5GB)를 넘어서 " +
                "로딩 중에 멈추거나 꺼져요. 지난 게임 기록에 '메모리 부족'이 있으면 이 경우예요.",
            listOf(
                "아래 '설치된 모드 관리 열기'를 눌러요.",
                "지금 안 하는 큰 모드(딸기잼, Spring/Winter Collab 등)를 꺼요. 용량이 큰 것부터 끄면 효과가 커요.",
                "'저장하고 게임 실행'을 눌러요. 다음 실행부터 꺼진 모드는 안 불러와요.",
                "그래도 튕기면 '모두 끄기(순정)'로 켜지는지 확인하고, 모드를 반씩 켜 가며 문제 모드를 찾아요.",
                "폰에서 다른 앱을 모두 닫으면 메모리가 더 생겨요.",
            ),
            listOf(Act.MODS, Act.RELAUNCH, Act.LOG),
            listOf("너무 많", "메모리 부족"),
        ),
        Topic(
            "game_crash", "게임이 켜지자마자 꺼져요 (충돌)",
            "새로 넣은 모드가 지금 Everest와 안 맞거나, 모드끼리 충돌하면 게임이 시작하다 꺼져요. 지난 게임 기록에 충돌 기록(error_log)이 있으면 이 경우예요.",
            listOf(
                "가장 최근에 넣은 모드를 '설치된 모드 관리'에서 꺼요.",
                "'Everest 다시 설치 예약'으로 Everest를 최신으로 올려요.",
                "그래도 안 되면 '모두 끄기(순정)'로 켜지는지 확인해요. 순정도 안 켜지면 Everest 재설치가 필요해요.",
                "설치 기록과 게임 화면을 캡처해서 물어보면 빨라요.",
            ),
            listOf(Act.MODS, Act.EVEREST, Act.RELAUNCH, Act.LOG),
            listOf("crash", "충돌"),
        ),
        Topic(
            "missing_deps", "게임 안에서 모드가 안 보이거나 '의존 모드 없음'이 떠요",
            "모드가 쓰는 다른 모드(의존 모드, 예: CollabUtils2)가 없거나 꺼져 있으면 그 모드가 안 불러와져요.",
            listOf(
                "게임 메인 화면 → Mod Options로 가요.",
                "'빠진 의존 모드 설치(Install Missing Dependencies)'가 있으면 누르고, 끝나면 게임을 다시 시작해요.",
                "'설치된 모드 관리'에서 필요한 모드가 꺼져 있지 않은지 봐요. 켤 때 '필요한 모드도 켤까요?'에서 '같이 켜기'를 누르면 돼요.",
            ),
            listOf(Act.MODS, Act.RELAUNCH),
            listOf("deps", "의존", "dependenc"),
        ),
        Topic(
            "no_game", "셀레스트를 못 찾았어요",
            "드로이드덱의 Steam에 셀레스트가 설치돼 있지 않거나, 아직 한 번도 실행하지 않아서 게임 폴더가 없어요.",
            listOf(
                "DroidDeck을 열고 Steam → 라이브러리에서 셀레스트를 설치해요.",
                "셀레스트를 한 번 실행했다가 꺼요. (게임 폴더가 만들어져요)",
                "'셀레스트 다시 실행'을 눌러요.",
            ),
            listOf(Act.DROIDDECK, Act.RELAUNCH),
            listOf("셀레스트 폴더"),
        ),
        Topic(
            "network", "인터넷 연결 문제로 못 받았어요",
            "폰이나 드로이드덱의 인터넷이 끊겼거나, GameBanana·GitHub 서버가 잠깐 응답하지 않았어요.",
            listOf(
                "Wi-Fi나 데이터가 켜져 있는지 확인해요. 불안정하면 다른 Wi-Fi로 바꿔 봐요.",
                "모드는 GameBanana에서 다시 공유하면 받던 곳부터 이어서 받아요.",
                "Everest를 받다 실패했다면 '셀레스트 다시 실행'을 누르면 다시 시도해요.",
                "계속 안 되면 서버 점검일 수 있어요. 몇 분 뒤 다시 해 봐요.",
            ),
            listOf(Act.WIFI, Act.GAMEBANANA, Act.RELAUNCH, Act.LOG),
            listOf("다운로드 실패", "서버 응답", "timeout", "timed out", "unable to resolve", "unknownhost", "failed to connect",
                "connection", "socket", "끊겼", "리다이렉트"),
        ),
        Topic(
            "storage", "저장 공간이 부족해요",
            "모드나 Everest 파일을 저장·복사·압축 해제할 공간이 모자라요. 큰 모드는 1GB가 넘기도 해요.",
            listOf(
                "폰 저장공간 설정에서 남은 공간을 확인하고 필요 없는 파일·앱을 지워요.",
                "받다가 멈춘 대기 중인 모드가 있으면 '대기 중인 모드 지우기'로 정리해요.",
                "공간을 만든 뒤 모드를 다시 공유하거나 '셀레스트 다시 실행'을 눌러요.",
            ),
            listOf(Act.STORAGE, Act.CLEAR_PENDING, Act.RELAUNCH),
            listOf("압축 풀기 실패", "복사 실패", "저장 실패", "no space", "enospc", "공간"),
        ),
        Topic(
            "proton", "Proton을 못 찾았어요",
            "셀레스트(Windows판)를 실행하는 Proton이 드로이드덱 Steam에 아직 없어요.",
            listOf(
                "DroidDeck → Steam → 라이브러리 → 셀레스트 → ⚙ → 속성 → 호환성으로 가요.",
                "'특정 Steam Play 호환성 도구 사용'을 켜고 Proton을 골라요.",
                "셀레스트를 한 번 실행해서 Proton이 다 받아질 때까지 기다린 뒤 꺼요.",
                "'셀레스트 다시 실행'을 눌러요.",
            ),
            listOf(Act.DROIDDECK, Act.RELAUNCH),
            listOf("proton"),
        ),
        Topic(
            "everest_install", "Everest 설치가 실패했어요",
            "Everest 설치기가 실행 중에 메모리가 모자라거나 오류가 났어요. 첫 설치는 몇 분 걸리고, 그동안 다른 앱이 메모리를 쓰면 실패하기 쉬워요.",
            listOf(
                "폰에서 다른 앱을 모두 닫아요. 가능하면 폰을 다시 켜요.",
                "'Everest 다시 설치 예약'을 누르면 게임을 켜면서 다시 설치해요. 몇 분 기다려 주세요.",
                "세 번 넘게 실패하면 설치 기록을 캡처해서 물어봐 주세요.",
            ),
            listOf(Act.EVEREST, Act.LOG),
            listOf("설치기 오류", "everest 설치 실패", "outofmemory"),
        ),
        Topic(
            "exe", "게임 실행 파일을 못 만들었어요",
            "Everest 설치 뒤 Celeste.exe를 만드는 단계가 실패했어요. 게임 파일 일부가 빠졌을 수 있어요.",
            listOf(
                "DroidDeck → Steam → 셀레스트 → 속성 → 설치된 파일 → '게임 파일 무결성 확인'을 해요.",
                "'Everest 다시 설치 예약'을 눌러요.",
            ),
            listOf(Act.DROIDDECK, Act.EVEREST, Act.LOG),
            listOf("celeste.exe"),
        ),
        Topic(
            "everest_too_new", "모드가 아직 없는 새 Everest를 요구해요",
            "이 모드는 지금 받을 수 있는 가장 새 Everest보다도 높은 버전이 있어야 돌아가요. 모드가 너무 최신이라 Everest가 아직 따라오지 못한 상태예요.",
            listOf(
                "며칠 뒤 Everest가 새로 나오면 그때 게임을 켜면 자동으로 업데이트돼요.",
                "급하면 GameBanana 모드 페이지에서 이전 버전 파일을 받아요.",
                "이 모드 때문에 다른 모드도 안 들어가니, 우선 '대기 중인 모드 지우기'로 빼 두는 게 좋아요.",
            ),
            listOf(Act.CLEAR_PENDING, Act.GAMEBANANA, Act.RELAUNCH),
            listOf("이상을 요구"),
        ),
        Topic(
            "bad_link", "받을 모드 파일이 없어요",
            "공유한 링크가 셀레스트 모드 페이지가 아니거나, 그 모드에 zip 파일이 없어요.",
            listOf(
                "GameBanana에서 셀레스트 모드 페이지(주소에 gamebanana.com/mods/숫자)를 연 상태에서 공유해요.",
                "또는 모드 페이지의 '1-click install' 버튼을 눌러요.",
            ),
            listOf(Act.GAMEBANANA),
            listOf("zip 파일을 못 찾", "모드 링크가 아니"),
        ),
        Topic(
            "broken_zip", "받은 모드 파일이 깨졌어요",
            "다운로드 중에 연결이 흔들려 파일이 망가졌어요.",
            listOf(
                "인터넷이 안정적인지 확인해요.",
                "GameBanana에서 같은 모드를 다시 공유해서 받아요.",
            ),
            listOf(Act.WIFI, Act.GAMEBANANA, Act.CLEAR_PENDING),
            listOf("깨졌", "broken"),
        ),
        Topic(
            "files_perm", "모든 파일 접근 권한이 없어요",
            "모드를 Download/CelestePad 폴더에 저장하고 드로이드덱이 남긴 기록을 읽으려면 이 권한이 필요해요.",
            listOf("'모든 파일 접근 권한 열기'를 누르고 '셀레스트 매니저'를 켜요.", "돌아와서 모드를 다시 공유해요."),
            listOf(Act.FILES_PERM),
            listOf("모든 파일 접근"),
        ),
        Topic(
            "stuck", "설치가 너무 오래 걸려요",
            "Everest 첫 설치는 10분 넘게 걸리기도 해요. 20분이 지나도 안 끝나면 설치기가 멈췄을 수 있어요.",
            listOf(
                "드로이드덱 화면에서 오류 창이 떠 있으면 OK를 눌러요.",
                "게임을 끄고 '셀레스트 다시 실행'을 눌러요.",
                "설치 기록에서 마지막 줄을 확인해요.",
            ),
            listOf(Act.DROIDDECK, Act.RELAUNCH, Act.LOG),
            listOf("20분"),
        ),
        Topic(
            "mods_list", "셀레스트를 켰는데 설치된 모드 목록이 안 떠요",
            "목록은 게임을 켤 때 훅(hook.sh)이 만들어요. 훅이 안 돌았거나(실행 옵션 없음), 폰에 예전 훅 파일이 남아 있었거나, 목록을 만들다 실패하면 안 떠요.",
            listOf(
                "앱을 열면 훅 파일을 자동으로 최신으로 바꿔요. 이 화면을 연 뒤 셀레스트를 한 번 더 켜요.",
                "그래도 안 뜨면 설정 도우미의 '셀레스트 켜서 확인하기'로 실행 옵션이 들어갔는지 확인해요.",
                "설치 기록에 '모드 목록: n개'가 있는지 봐요. 없으면 그 근처 오류를 캡처해서 물어봐 주세요.",
            ),
            listOf(Act.RELAUNCH, Act.SETUP, Act.MODS, Act.LOG),
            listOf("목록이 안"),
        ),
        Topic(
            "launch_option", "게임은 켜지는데 모드가 안 들어가요 (실행 옵션)",
            "스팀 실행 옵션이 없으면 게임 직전에 hook.sh가 돌지 않아서 모드를 넣지 못해요.",
            listOf(
                "'실행 옵션 복사'를 누르면 글이 복사되고 DroidDeck이 열려요.",
                "Steam → 라이브러리 → 셀레스트 → ⚙ → 속성 → 일반 → 실행 옵션 칸을 비우고 붙여 넣어요.",
                "셀레스트를 실행해요. 앱의 '설치 기록 보기'에 기록이 생기면 제대로 된 거예요.",
            ),
            listOf(Act.COPY_OPTION, Act.DROIDDECK, Act.LOG),
            listOf("실행 옵션"),
        ),
        Topic(
            "controller", "컨트롤러 버튼이 안 떠요",
            "Shizuku가 꺼져 있거나(폰을 다시 켜면 꺼져요), 권한이 빠졌어요.",
            listOf(
                "Shizuku 앱을 열고 '시작'을 눌러요.",
                "'Shizuku 권한 요청'과 '다른 앱 위에 표시' 권한을 확인해요.",
                "앱에서 '컨트롤러 켜기'를 눌러요.",
            ),
            listOf(Act.SHIZUKU_APP, Act.SHIZUKU_PERM, Act.OVERLAY_PERM, Act.SETUP),
        ),
    )

    val GENERIC = Topic(
        "generic", "설치 중 문제가 생겼어요",
        "아래 오류 내용과 설치 기록을 보면 원인을 찾을 수 있어요.",
        listOf("'셀레스트 다시 실행'으로 한 번 더 시도해요.", "같은 오류가 또 나면 설치 기록을 캡처해서 물어봐 주세요."),
        listOf(Act.RELAUNCH, Act.LOG),
    )

    fun byId(id: String?): Topic? = ALL.firstOrNull { it.id == id }

    /** 오류 문구에 맞는 항목 (못 찾으면 GENERIC) */
    fun match(msg: String): Topic {
        val m = msg.lowercase()
        // 문구가 겹칠 수 있는 것부터 먼저 본다
        val first = listOf("stuck", "everest_too_new", "files_perm", "bad_link").mapNotNull { byId(it) }
        return (first + ALL).firstOrNull { t -> t.keys.any { m.contains(it.lowercase()) } } ?: GENERIC
    }

    /** lastrun.txt 코드 → 항목 */
    fun forLastRun(code: String): Topic? = when (code.substringBefore(':')) {
        "oom" -> byId("too_many_mods")
        "crash" -> byId("game_crash")
        "deps" -> byId("missing_deps")
        else -> null
    }

    fun lastRunLabel(code: String): String = when (code.substringBefore(':')) {
        "oom" -> "메모리 부족 (모드가 너무 많을 수 있어요)"
        "crash" -> "게임 충돌"
        "deps" -> "의존 모드 없음"
        else -> code
    }
}
