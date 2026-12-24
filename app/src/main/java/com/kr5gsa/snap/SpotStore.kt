package com.kr5gsa.snap

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.content.edit

/**
 * v0.9.0: 장소·방문 기록 저장소 (SharedPreferences 기반)
 *
 * - 내 장소(custom_spots_v1): 주소 대신 호텔·건물·가게 이름을 직접 적어 저장. 현재 위치 좌표가 있으면 함께 저장해 지도에 표시.
 * - 방문 기록(visit_records_v1): 스팟 이름 → {count, lastVisitedAt}. 공식 20곳·인기 15곳·내 장소 모두 기록하며
 *   재방문할 때마다 count 가 +1 쌓입니다.
 * - 예전 visited_spots_v1(문자열 Set, 공식 20곳 체크)은 처음 읽을 때 count=1 로 자동 이관하고
 *   이후에도 count>=1 인 이름 집합으로 계속 동기화해 예전 데이터와 호환을 유지합니다.
 */
enum class PlaceKind(val label: String) {
    OFFICIAL("공식"),
    POPULAR("인기"),
    CUSTOM("내 장소")
}

/** 지도·목록에서 함께 다루는 장소 한 곳. [lat]/[lng] 가 null 이면 좌표가 없어 지도에는 표시하지 않습니다. */
data class PlaceItem(
    val name: String,
    val lat: Double?,
    val lng: Double?,
    val kind: PlaceKind
) {
    val hasCoordinates: Boolean get() = lat != null && lng != null

    fun toSpot(): Spot? = if (lat != null && lng != null) {
        Spot(name, lat, lng, isOfficial = kind == PlaceKind.OFFICIAL)
    } else null
}

data class CustomSpot(
    val name: String,
    val lat: Double?,
    val lng: Double?,
    val createdAt: Long
)

data class VisitRecord(
    val count: Int,
    val lastVisitedAt: Long
)

class SpotStore(context: Context) {

    companion object {
        const val KEY_CUSTOM_SPOTS = "custom_spots_v1"
        const val KEY_VISIT_RECORDS = "visit_records_v1"
        const val KEY_LEGACY_VISITED = "visited_spots_v1"

        /** 체크리스트용 짧은 상태: 미방문 / 1회 방문 · 12/24 / 재방문 2회 · 12/24 */
        fun formatVisitShort(record: VisitRecord?): String {
            if (record == null || record.count <= 0) return "미방문"
            val date = if (record.lastVisitedAt > 0L) {
                " · " + SimpleDateFormat("MM/dd", Locale.US).format(Date(record.lastVisitedAt))
            } else ""
            return if (record.count == 1) "1회 방문$date" else "재방문 ${record.count}회$date"
        }

        /** 지도 상세 카드용: 미방문 / 1회 방문 · 12/24 17:10 / 재방문 2회 · 12/24 17:10 */
        fun formatVisitDateTime(record: VisitRecord?): String {
            if (record == null || record.count <= 0) return "미방문"
            val date = if (record.lastVisitedAt > 0L) {
                " · " + SimpleDateFormat("MM/dd HH:mm", Locale.US).format(Date(record.lastVisitedAt))
            } else ""
            return if (record.count == 1) "1회 방문$date" else "재방문 ${record.count}회$date"
        }
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ visit records

    /** 예전 visited_spots_v1(Set<String>) → visit_records_v1 최초 1회 이관 */
    private fun migrateLegacyIfNeeded() {
        if (prefs.contains(KEY_VISIT_RECORDS)) return
        val legacy = prefs.getStringSet(KEY_LEGACY_VISITED, null) ?: return
        if (legacy.isEmpty()) return
        val obj = JSONObject()
        for (name in legacy) {
            if (name.isBlank()) continue
            obj.put(name, JSONObject().put("count", 1).put("lastVisitedAt", 0L))
        }
        if (obj.length() > 0) {
            prefs.edit { putString(KEY_VISIT_RECORDS, obj.toString()) }
        }
    }

    private fun loadRecords(): LinkedHashMap<String, VisitRecord> {
        migrateLegacyIfNeeded()
        val map = LinkedHashMap<String, VisitRecord>()
        val raw = prefs.getString(KEY_VISIT_RECORDS, null) ?: return map
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                val o = obj.optJSONObject(name) ?: continue
                val count = o.optInt("count", 0)
                if (count <= 0) continue
                map[name] = VisitRecord(count, o.optLong("lastVisitedAt", 0L))
            }
        } catch (_: Throwable) {
            // 손상된 JSON 은 무시하고 빈 기록으로 시작합니다.
        }
        return map
    }

    private fun saveRecords(map: Map<String, VisitRecord>) {
        val obj = JSONObject()
        val legacy = HashSet<String>()
        for ((name, rec) in map) {
            if (rec.count <= 0) continue
            obj.put(name, JSONObject().put("count", rec.count).put("lastVisitedAt", rec.lastVisitedAt))
            legacy.add(name)
        }
        // 예전 버전 호환용 미러 (count >= 1 인 이름)
        prefs.edit {
            putString(KEY_VISIT_RECORDS, obj.toString())
            putStringSet(KEY_LEGACY_VISITED, legacy)
        }
    }

    fun allRecords(): Map<String, VisitRecord> = loadRecords()

    fun getRecord(name: String?): VisitRecord? {
        val key = name?.trim() ?: return null
        return loadRecords()[key]
    }

    fun getCount(name: String?): Int = getRecord(name)?.count ?: 0

    /** 방문 +1. 몇 번이든 다시 방문할 때마다 count 가 쌓입니다. */
    fun incrementVisit(name: String, nowMs: Long = System.currentTimeMillis()): VisitRecord? {
        val key = name.trim()
        if (key.isEmpty()) return null
        val map = loadRecords()
        val next = VisitRecord((map[key]?.count ?: 0) + 1, nowMs)
        map[key] = next
        saveRecords(map)
        return next
    }

    /** 방문 -1 (실수로 누른 것 되돌리기). 0이 되면 기록에서 지웁니다. */
    fun decrementVisit(name: String): VisitRecord? {
        val key = name.trim()
        if (key.isEmpty()) return null
        val map = loadRecords()
        val cur = map[key] ?: return null
        return if (cur.count <= 1) {
            map.remove(key)
            saveRecords(map)
            null
        } else {
            val next = VisitRecord(cur.count - 1, cur.lastVisitedAt)
            map[key] = next
            saveRecords(map)
            next
        }
    }

    fun setVisitedAtLeastOne(name: String, nowMs: Long = System.currentTimeMillis()): VisitRecord? {
        val key = name.trim()
        if (key.isEmpty()) return null
        val map = loadRecords()
        val cur = map[key]
        if (cur != null && cur.count >= 1) return cur
        val next = VisitRecord(1, nowMs)
        map[key] = next
        saveRecords(map)
        return next
    }

    fun clearVisit(name: String) {
        val key = name.trim()
        if (key.isEmpty()) return
        val map = loadRecords()
        if (map.remove(key) != null) saveRecords(map)
    }

    /** 공식 20곳 중 count >= 1 인 곳의 개수 (완료 X/20) */
    fun officialCompletedCount(officialNames: List<String>): Int {
        val map = loadRecords()
        return officialNames.count { (map[it]?.count ?: 0) >= 1 }
    }

    /** 방문 기록이 있는 모든 장소(공식·인기·내 장소)의 총 방문 횟수 (재방문 포함) */
    fun totalVisitCount(): Int = loadRecords().values.sumOf { it.count }

    /** 공식 20곳의 총 방문 횟수 (재방문 포함) */
    fun totalOfficialVisitCount(officialNames: List<String>): Int {
        val map = loadRecords()
        return officialNames.sumOf { map[it]?.count ?: 0 }
    }

    // ------------------------------------------------------------ custom spots

    fun getCustomSpots(): List<CustomSpot> {
        val raw = prefs.getString(KEY_CUSTOM_SPOTS, null) ?: return emptyList()
        val list = ArrayList<CustomSpot>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").trim()
                if (name.isEmpty()) continue
                val lat = if (o.has("lat") && !o.isNull("lat")) o.optDouble("lat").takeIf { !it.isNaN() } else null
                val lng = if (o.has("lng") && !o.isNull("lng")) o.optDouble("lng").takeIf { !it.isNaN() } else null
                list.add(CustomSpot(name, lat, lng, o.optLong("createdAt", 0L)))
            }
        } catch (_: Throwable) {
            // 손상된 JSON 은 무시
        }
        return list
    }

    private fun saveCustomSpots(list: List<CustomSpot>) {
        val arr = JSONArray()
        for (s in list) {
            val o = JSONObject()
            o.put("name", s.name)
            if (s.lat != null && s.lng != null) {
                o.put("lat", s.lat)
                o.put("lng", s.lng)
            } else {
                o.put("lat", JSONObject.NULL)
                o.put("lng", JSONObject.NULL)
            }
            o.put("createdAt", s.createdAt)
            arr.put(o)
        }
        prefs.edit { putString(KEY_CUSTOM_SPOTS, arr.toString()) }
    }

    /**
     * 내 장소 저장(이름 같으면 갱신). [lat]/[lng] 가 null 이면 기존 좌표를 유지합니다.
     * @return 새로 추가됐으면 true, 이미 있던 이름을 갱신했으면 false
     */
    fun addOrUpdateCustomSpot(name: String, lat: Double?, lng: Double?, createdAt: Long = System.currentTimeMillis()): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val list = getCustomSpots().toMutableList()
        val idx = list.indexOfFirst { it.name == clean }
        if (idx >= 0) {
            val old = list[idx]
            val newLat = lat ?: old.lat
            val newLng = lng ?: old.lng
            list[idx] = old.copy(lat = newLat, lng = newLng)
            saveCustomSpots(list)
            return false
        }
        list.add(0, CustomSpot(clean, lat, lng, createdAt))
        saveCustomSpots(list)
        return true
    }

    fun removeCustomSpot(name: String): Boolean {
        val clean = name.trim()
        val list = getCustomSpots().toMutableList()
        val removed = list.removeAll { it.name == clean }
        if (removed) saveCustomSpots(list)
        return removed
    }
}
