package com.kr5gsa.snap

/**
 * v0.8.1: 체험단 필수 해시태그·멘션을 어떤 경로로 공유해도 빠지지 않게 보정합니다.
 *
 * - 필수 해시태그: #광고 #KT5G네트워크슬라이싱 #KT5G #KTSA
 * - 인스타그램 멘션: @kt.corp
 *
 * 저장된 값이 비어 있거나 구버전 값(예: v0.6.0의 #광고가 빠진 기본값)이어도 필수 항목을 앞에 채워
 * 돌려주고, 사용자가 직접 추가한 태그는 뒤에 그대로 남겨 둡니다.
 */
object ShareTags {
    val REQUIRED_HASHTAGS: List<String> = listOf("#광고", "#KT5G네트워크슬라이싱", "#KT5G", "#KTSA")
    const val REQUIRED_MENTION = "@kt.corp"
    const val DEFAULT_HASHTAGS = "#광고 #KT5G네트워크슬라이싱 #KT5G #KTSA"
    const val DEFAULT_MENTION = "@kt.corp"

    private val SPLIT = Regex("[\\s,]+")

    /** 저장·입력된 해시태그 문자열에 필수 해시태그 4개가 모두 들어가도록 보정합니다.
     *  필수 태그는 항상 정해진 순서·표기로 앞에 두고, 사용자가 추가한 태그는 뒤에 그대로 둡니다. */
    fun normalizeHashtags(raw: String?): String {
        val tokens = raw.orEmpty().split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        val result = ArrayList<String>(REQUIRED_HASHTAGS)
        for (token in tokens) {
            if (result.any { it.equals(token, ignoreCase = true) }) continue
            result.add(token)
        }
        return result.joinToString(" ")
    }

    /** 멘션 문자열에 @kt.corp가 들어가도록 보정합니다(비어 있으면 기본값). */
    fun normalizeMention(raw: String?): String {
        val tokens = raw.orEmpty().split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it.startsWith("@")) it else "@$it" }
        val result = ArrayList<String>()
        if (tokens.none { it.equals(REQUIRED_MENTION, ignoreCase = true) }) result.add(REQUIRED_MENTION)
        for (token in tokens) {
            if (result.any { it.equals(token, ignoreCase = true) }) continue
            result.add(token)
        }
        return result.joinToString(" ")
    }

    /** 캡션 끝에 붙는 태그 블록: 멘션 줄 + 필수 해시태그 줄 */
    fun captionFooter(rawTags: String?, rawMention: String?): String {
        val mention = normalizeMention(rawMention)
        val tags = normalizeHashtags(rawTags)
        return "$mention\n$tags"
    }
}
