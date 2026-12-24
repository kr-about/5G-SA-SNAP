package com.kr5gsa.snap

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 장소 하나.
 * - [isOfficial] = true  : KT 5G SA 체험단 지정 스팟 20곳 (전단지 기준, 방문 기록 대상)
 * - [isOfficial] = false : v0.8.2에서 사진 태그용으로 추가한 인기·유명 장소 15곳 (방문 기록 대상 아님)
 */
data class Spot(
    val name: String,
    val lat: Double,
    val lng: Double,
    val isOfficial: Boolean = true
)

object Spots {

    /** 현재 위치가 장소와 이 거리 안이면 가까운 곳으로 제안합니다. */
    const val MATCH_RADIUS_METERS = 1500.0

    private const val EARTH_RADIUS_M = 6_371_000.0

    /** KT 5G SA 체험단 지정 스팟 20곳 — 순서·이름을 바꾸면 '완료 X/20' 방문 기록이 깨집니다. */
    val ALL: List<Spot> = listOf(
        Spot("서울 명동 일대", 37.56200, 126.98550),
        Spot("서울 광화문광장", 37.57278, 126.97686),
        Spot("서울 잠실 롯데월드타워", 37.51255, 127.10268),
        Spot("용인 에버랜드", 37.29197, 127.20262),
        Spot("대전 엑스포과학공원 한빛탑", 36.37663, 127.38806),
        Spot("광주 국립아시아문화전당", 35.14727, 126.92081),
        Spot("대구 이월드", 35.85217, 128.56603),
        Spot("부산 영화의 전당", 35.17122, 129.12666),
        Spot("서울 고척 스카이돔", 37.49819, 126.86707),
        Spot("서울 올림픽공원 KSPO DOME", 37.51922, 127.12747),
        Spot("인천 인스파이어 아레나", 37.46678, 126.39064),
        Spot("서울 여의도 한강공원 눈썰매장", 37.52650, 126.93080),
        Spot("서울 뚝섬 한강공원 눈썰매장", 37.52983, 127.06811),
        Spot("서울광장 스케이트장", 37.56564, 126.97799),
        Spot("서울 보신각 일대", 37.56985, 126.98361),
        Spot("인천 정서진", 37.55701, 126.60472),
        Spot("대구 국채보상운동 기념공원", 35.86870, 128.60196),
        Spot("울산 간절곶", 35.35921, 129.36179),
        Spot("부산 광안리 해수욕장", 35.15089, 129.11678),
        Spot("부산 해운대 해수욕장", 35.15929, 129.15861)
    )

    /** v0.8.2: 지정 20곳 외에 사진·HUD 장소 태그용으로 추가한 국내 인기·유명 장소 15곳 (WGS84) */
    val POPULAR: List<Spot> = listOf(
        Spot("서울 을지로·힙지로 일대", 37.5660, 126.9919, isOfficial = false),
        Spot("서울 시청·덕수궁 돌담길", 37.5658, 126.9752, isOfficial = false),
        Spot("서울 종로·익선동 한옥거리", 37.5743, 126.9896, isOfficial = false),
        Spot("서울 성수동 카페거리", 37.5446, 127.0560, isOfficial = false),
        Spot("서울 홍대입구·연남동", 37.5569, 126.9238, isOfficial = false),
        Spot("서울 강남역 일대", 37.4979, 127.0276, isOfficial = false),
        Spot("서울 삼성역 코엑스", 37.5117, 127.0592, isOfficial = false),
        Spot("서울 더현대 서울 (여의도)", 37.5259, 126.9284, isOfficial = false),
        Spot("서울 용산 아이파크몰", 37.5299, 126.9648, isOfficial = false),
        Spot("서울 서울역", 37.5547, 126.9707, isOfficial = false),
        Spot("서울 남산 N서울타워", 37.5512, 126.9882, isOfficial = false),
        Spot("서울 동대문 DDP", 37.5669, 127.0095, isOfficial = false),
        Spot("서울 한강공원 반포지구", 37.5103, 126.9959, isOfficial = false),
        Spot("인천국제공항 제1여객터미널", 37.4602, 126.4407, isOfficial = false),
        Spot("부산역", 35.1152, 129.0422, isOfficial = false)
    )

    /** 공식 20곳 이름 (방문 기록 키와 호환) */
    val NAMES: List<String> = ALL.map { it.name }

    val POPULAR_NAMES: List<String> = POPULAR.map { it.name }

    /** 공식 20곳 + 인기 15곳 = 35곳 (장소 태그 선택 목록) */
    val ALL_PLACES: List<Spot> = ALL + POPULAR

    fun byName(name: String?): Spot? = ALL_PLACES.firstOrNull { it.name == name?.trim() }

    /** Haversine 거리 (m) */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_M * c
    }

    /** 지정 스팟 20곳 중 가장 가까운 곳. [maxMeters] 밖이면 null. */
    fun nearestOfficial(lat: Double, lng: Double, maxMeters: Double = MATCH_RADIUS_METERS): Pair<Spot, Double>? =
        nearestIn(ALL, lat, lng, maxMeters)

    /** 인기 장소 15곳 중 가장 가까운 곳. [maxMeters] 밖이면 null. */
    fun nearestPopular(lat: Double, lng: Double, maxMeters: Double = MATCH_RADIUS_METERS): Pair<Spot, Double>? =
        nearestIn(POPULAR, lat, lng, maxMeters)

    /** 공식 20곳 + 인기 15곳(35곳) 중 가장 가까운 곳. [maxMeters] 밖이면 null. */
    fun nearestAny(lat: Double, lng: Double, maxMeters: Double = MATCH_RADIUS_METERS): Pair<Spot, Double>? =
        nearestIn(ALL_PLACES, lat, lng, maxMeters)

    /** 기존 호환용 — 지정 스팟 20곳 중 가장 가까운 곳 (GPS 자동 매칭) */
    fun nearest(lat: Double, lng: Double, maxMeters: Double = MATCH_RADIUS_METERS): Pair<Spot, Double>? =
        nearestOfficial(lat, lng, maxMeters)

    private fun nearestIn(list: List<Spot>, lat: Double, lng: Double, maxMeters: Double): Pair<Spot, Double>? {
        var best: Pair<Spot, Double>? = null
        for (s in list) {
            val d = distanceMeters(lat, lng, s.lat, s.lng)
            if (best == null || d < best.second) best = s to d
        }
        return best?.takeIf { it.second <= maxMeters }
    }

    /** 120m / 1.2km 처럼 사람이 읽기 쉬운 거리 표기 */
    fun formatDistance(meters: Double): String =
        if (meters < 1000.0) "${Math.round(meters)}m" else String.format(java.util.Locale.US, "%.1fkm", meters / 1000.0)
}
