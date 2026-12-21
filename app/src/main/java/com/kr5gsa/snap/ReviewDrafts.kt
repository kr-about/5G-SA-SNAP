package com.kr5gsa.snap

/**
 * v0.8.0: 채널별 후기 초안 자동 생성.
 *
 * - 인스타: 300자 이상의 자연스러운 후기 문구 (측정 장소·DL/UL·지연/지터·@kt.corp·필수 해시태그)
 * - 블로그: 1,000자 이상의 구조화된 후기 골격 ([사진 N] 배치 표시·측정값·해시태그·필수 고지 문구)
 *   ※ 고지 문구(체험 기회 제공 안내)는 블로그에만 들어갑니다. (유지원님 명시 규칙)
 * - 유튜브: 쇼츠/가로형 영상 설명 템플릿 (측정값·태그)
 */
object ReviewDrafts {

    data class Params(
        val location: String,
        val badge: String,
        val stability: StabilityLevel,
        val download: String,
        val upload: String,
        val latency: String,
        val jitter: String,
        val timestamp: String,
        val tags: String,
        val mention: String
    )

    private fun hasUpload(upload: String): Boolean {
        val v = upload.trim().toDoubleOrNull() ?: return false
        return v > 0.0
    }

    private fun instaInterpret(stability: StabilityLevel): String = when (stability) {
        StabilityLevel.ULTRA_LOW ->
            "지연과 지터가 모두 낮아 영상통화·클라우드 게임도 끊김 없이 매끄럽게 돌아갔어요."
        StabilityLevel.STABLE ->
            "지연과 지터 모두 안정 구간이라 영상 스트리밍과 대용량 업로드도 쾌적했어요."
        StabilityLevel.NORMAL ->
            "지연은 보통 구간이지만 다운로드·업로드 모두 고르게 나와 실사용에는 무리 없었어요."
        StabilityLevel.LOADED ->
            "사람이 몰리는 시간대라 지터가 조금 있었지만 다운로드 속도는 기대 이상으로 잘 나왔어요."
        StabilityLevel.UNKNOWN ->
            "다운로드·업로드·지연을 현장에서 바로 측정해 사진에 그대로 담았어요."
    }

    private fun blogVerdict(stability: StabilityLevel): String = when (stability) {
        StabilityLevel.ULTRA_LOW ->
            "지연과 지터가 모두 낮아 초저지연 안정 구간으로 판정됐습니다. 영상통화와 클라우드 게임처럼 반응 속도가 중요한 작업도 무리 없이 소화할 수 있는 수준입니다."
        StabilityLevel.STABLE ->
            "지연과 지터 모두 안정 구간에 들어와 영상 스트리밍과 대용량 업로드도 쾌적하게 쓸 수 있는 수준이었습니다."
        StabilityLevel.NORMAL ->
            "지연은 보통 구간이지만 다운로드와 업로드가 고르게 나와 일상적인 활용에는 부족함이 없었습니다."
        StabilityLevel.LOADED ->
            "사람이 몰리는 혼잡한 시간대라 지터가 다소 높게 나왔지만, 다운로드 속도는 기대 이상으로 잘 나왔습니다."
        StabilityLevel.UNKNOWN ->
            "측정값과 함께 현장 분위기를 사진으로 남겨 두었습니다."
    }

    /** v0.8.1: 어떤 채널·공유 경로로 만들어도 필수 해시태그(#광고 #KT5G네트워크슬라이싱 #KT5G #KTSA)와
     *  멘션(@kt.corp)이 빠지지 않도록 여기서 한 번 더 보정합니다. */
    fun build(channel: MainActivity.ShareChannel?, p: Params): String {
        val safe = p.copy(
            tags = ShareTags.normalizeHashtags(p.tags),
            mention = ShareTags.normalizeMention(p.mention)
        )
        return when (channel) {
            MainActivity.ShareChannel.INSTAGRAM -> instagram(safe)
            MainActivity.ShareChannel.BLOG -> blog(safe)
            MainActivity.ShareChannel.YOUTUBE -> youtube(safe)
            null -> generic(safe)
        }
    }

    // ------------------------------------------------------------ 인스타그램 (300자+)

    private fun instagram(p: Params): String {
        val ulLine = if (hasUpload(p.upload)) {
            "⬆️ 업로드 ${p.upload} Mbps\n"
        } else {
            ""
        }
        val ulSentence = if (hasUpload(p.upload)) {
            "업로드도 ${p.upload} Mbps로 나와서 현장에서 사진·영상을 바로 올리기에 충분했어요.\n"
        } else {
            ""
        }
        return buildString {
            appendLine("📍 ${p.location} — KT 5G SA 속도 직접 재봤어요 ⚡")
            appendLine()
            appendLine("📡 ${p.badge}")
            appendLine("⬇️ 다운로드 ${p.download} Mbps")
            append(ulLine)
            appendLine("⏱️ 지연 ${p.latency} ms · 지터 ${p.jitter} ms")
            appendLine()
            appendLine(instaInterpret(p.stability))
            if (ulSentence.isNotEmpty()) appendLine(ulSentence.trimEnd())
            appendLine("측정 결과는 사진 위 HUD에 그대로 남아 있어서 나중에 보더라도 언제 어디서 찍었는지 한눈에 알 수 있어요.")
            appendLine("인파가 많은 ${p.location} 한가운데서도 5G SA 연결이 흔들리지 않고 꾸준히 유지됐어요. 사진에 찍힌 수치 그대로라 현장 분위기와 함께 기록하기 좋았습니다 📸")
            appendLine()
            if (p.mention.isNotBlank()) appendLine(p.mention)
            append(p.tags)
        }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    // ------------------------------------------------------------ 블로그 (1,000자+, 고지 문구 포함)

    private fun blog(p: Params): String {
        val ulSentence = if (hasUpload(p.upload)) {
            "업로드는 ${p.upload} Mbps로 측정됐고, "
        } else {
            "업로드는 이번 측정에서 확인되지 않았고, "
        }
        val ulResult = if (hasUpload(p.upload)) {
            "업로드 ${p.upload} Mbps, "
        } else {
            ""
        }
        return buildString {
            appendLine("KT 5G 네트워크 슬라이싱 체험 후기 — ${p.location}에서 측정한 5G SA 속도 기록")
            appendLine()
            appendLine(MainActivity.BLOG_DISCLOSURE)
            appendLine()
            appendLine("안녕하세요. 오늘은 ${p.location}에서 KT 5G SA(단독모드) 네트워크를 직접 측정해 봤어요. 스마트폰 화면에 위치·시각·속도·지연을 그대로 얹어 사진으로 남겨 주는 앱으로 기록했고, 현장에서 보고 느낀 점을 정리해 봅니다.")
            appendLine()
            appendLine("[사진 1] 현장 도착 인증샷 — ${p.location} 전경")
            appendLine()
            appendLine("■ 현장 측정 결과 한눈에")
            appendLine("- 측정 장소: ${p.location}")
            appendLine("- 망 표시: ${p.badge}")
            appendLine("- 다운로드(DL): ${p.download} Mbps")
            appendLine("- 업로드(UL): ${if (hasUpload(p.upload)) "${p.upload} Mbps" else "미측정"}")
            appendLine("- 지연 시간(Latency): ${p.latency} ms")
            appendLine("- 지터(Jitter): ${p.jitter} ms")
            appendLine("- 안정성 판정: ${p.stability.label}")
            appendLine("- 측정 시각: ${p.timestamp}")
            appendLine()
            appendLine("[사진 2] 측정 앱 화면 — HUD에 표시된 다운로드·업로드·지연·지터 수치")
            appendLine()
            appendLine("■ 1. 5G SA(단독모드)란?")
            appendLine("5G SA는 5G NR 망만으로 통신하는 독립형(Standalone) 방식입니다. 기존 4G LTE 기지국을 앵커로 빌려 쓰는 NSA(비독립형)와 달리, 무선 구간 전체를 5G가 담당하기 때문에 지연 시간이 짧고 네트워크 슬라이싱처럼 5G 고유 기술을 제대로 활용할 수 있습니다. KT의 5G 네트워크 슬라이싱은 하나의 5G 망을 용도별로 나눠 마치 전용 차선처럼 쓸 수 있게 해 주는 기술입니다. 같은 시간, 같은 장소에서도 내 트래픽에 필요한 품질을 챙겨 줄 수 있다는 점이 핵심입니다.")
            appendLine()
            appendLine("■ 2. 현장에서 숫자로 보니")
            appendLine("다운로드는 ${p.download} Mbps가 나왔습니다. ${ulSentence}지연 시간은 ${p.latency} ms, 지터는 ${p.jitter} ms로 측정됐습니다. ${blogVerdict(p.stability)}")
            appendLine("[사진 3] 다운로드 속도 측정 직후 화면")
            appendLine("[사진 4] 업로드 속도 측정 화면")
            appendLine("[사진 5] 지연 시간·지터가 표시된 HUD 클로즈업")
            appendLine("[사진 6] 실제 사용 모습 — 영상 스트리밍, 사진·영상 업로드, 영상통화")
            appendLine()
            appendLine("■ 3. 실사용에서는 어땠나")
            appendLine("(이곳에 실제로 써 본 경험을 적어 주세요. 예: 영상 스트리밍 화질과 버퍼링 여부, 고화질 사진·영상 업로드 속도, 지도·내비게이션 반응, 영상통화 품질, 게임 지연 등)")
            appendLine()
            appendLine("■ 4. 아쉬운 점과 개선됐으면 하는 점")
            appendLine("(이곳에 솔직한 아쉬움을 적어 주세요. 예: 건물 안·지하에서의 속도 변화, 인파가 몰린 시간대의 지터, 배터리 소모, 요금제 관련 의견 등)")
            appendLine()
            appendLine("■ 5. 마무리")
            appendLine("${p.location}처럼 사람이 많이 모이는 현장에서도 5G SA 단독모드 연결이 안정적으로 유지됐습니다. 다운로드 ${p.download} Mbps, ${ulResult}지연 ${p.latency} ms라는 숫자로 5G 네트워크 슬라이싱의 체감 품질을 확인할 수 있었던 시간이었습니다. 끝까지 읽어 주셔서 감사합니다!")
            appendLine()
            appendLine("[사진 7] ${p.location} 주변 풍경")
            appendLine("[사진 8] 마무리 인증샷")
            appendLine()
            append(p.tags)
        }.trim()
    }

    // ------------------------------------------------------------ 유튜브 (쇼츠/가로형 설명)

    private fun youtube(p: Params): String {
        val stSuffix = if (p.stability != StabilityLevel.UNKNOWN) " · ${p.stability.label}" else ""
        val ulLine = if (hasUpload(p.upload)) "UL ${p.upload} Mbps\n" else ""
        return buildString {
            appendLine("📍 ${p.location} · KT 5G SA 속도 측정")
            appendLine()
            appendLine("DL ${p.download} Mbps")
            append(ulLine)
            appendLine("지연 ${p.latency} ms · 지터 ${p.jitter} ms")
            appendLine("${p.badge}$stSuffix")
            appendLine()
            appendLine("${p.badge}로 연결된 ${p.location} 현장에서 실제 속도를 그대로 담았습니다. HUD에 다운로드·업로드·지연·위치·시각이 함께 찍혀 있어 숫자로 바로 확인할 수 있어요. 5G SA가 실생활에서 얼마나 빠른지 직접 확인해 보세요 🎬")
            appendLine()
            if (p.mention.isNotBlank()) appendLine(p.mention)
            append(p.tags)
        }.trim()
    }

    // ------------------------------------------------------------ 범용 공유(공유하기 버튼)

    private fun generic(p: Params): String {
        val ulLine = if (hasUpload(p.upload)) "⬆️ 업로드 ${p.upload} Mbps\n" else ""
        return buildString {
            appendLine("📍 ${p.location}")
            if (p.stability != StabilityLevel.UNKNOWN) appendLine("🛰 ${p.stability.label}")
            appendLine("⚡ 다운로드 ${p.download} Mbps")
            append(ulLine)
            appendLine("⏱️ 지연 ${p.latency} ms · 지터 ${p.jitter} ms")
            // v0.8.1: 공유하기(범용) 캡션에도 멘션·필수 해시태그를 자동으로 붙입니다.
            appendLine()
            if (p.mention.isNotBlank()) appendLine(p.mention)
            append(p.tags)
        }.trim()
    }
}
