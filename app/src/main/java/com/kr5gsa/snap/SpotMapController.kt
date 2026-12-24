package com.kr5gsa.snap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

/**
 * v0.9.0: 하단 '🗺 스팟 맵' 탭 — osmdroid(OpenStreetMap) 지도 위에
 * 공식 20곳 · 인기 15곳 · 내 장소를 마커로 표시하고 방문 횟수(재방문)를 색·숫자로 구분합니다.
 *
 * - 미방문(파랑) / 1회 방문(민트) / 재방문 2+(골드, 숫자 표시)
 * - 인기 장소는 보라 테두리, 내 장소는 주황 테두리로 구분
 * - 마커를 탭하면 하단 상세 카드에서 🏷 태그로 쓰기 · +1 방문 · −1 · 삭제(내 장소만)
 */
class SpotMapController(
    private val activity: MainActivity,
    root: View,
    private val store: SpotStore,
    private val officialNames: List<String>,
    private val currentFix: () -> LocationHelper.Place?,
    private val onPickTag: (String) -> Unit,
    private val onAddCurrentPlace: () -> Unit,
    private val onRequestLocation: () -> Unit,
    private val onDataChanged: () -> Unit
) {

    private enum class MapFilter { ALL, OFFICIAL, VISITED, REVISIT, POPULAR, CUSTOM }

    private val colorUnvisited = 0xFF4F7CFF.toInt()   // 미방문 · 파랑
    private val colorOnce = 0xFF2BD98A.toInt()        // 1회 방문 · 민트
    private val colorRevisit = 0xFFFFB020.toInt()     // 재방문 2+ · 골드
    private val colorPopular = 0xFFA66BFF.toInt()     // 인기 · 보라
    private val colorCustom = 0xFFFF8A3D.toInt()      // 내 장소 · 주황

    private val mapView: MapView = root.findViewById(R.id.mapView)
    private val textSummary: TextView = root.findViewById(R.id.textMapSummary)
    private val textLegend: TextView = root.findViewById(R.id.textMapLegend)
    private val chipGroupFilter: ChipGroup = root.findViewById(R.id.chipGroupMapFilter)
    private val detailCard: MaterialCardView = root.findViewById(R.id.mapDetailCard)
    private val textDetailName: TextView = root.findViewById(R.id.textMapDetailName)
    private val textDetailBadge: TextView = root.findViewById(R.id.textMapDetailBadge)
    private val textDetailVisits: TextView = root.findViewById(R.id.textMapDetailVisits)
    private val textDetailDistance: TextView = root.findViewById(R.id.textMapDetailDistance)
    private val btnUseTag: View = root.findViewById(R.id.btnMapUseTag)
    private val btnPlus: View = root.findViewById(R.id.btnMapPlus)
    private val btnMinus: View = root.findViewById(R.id.btnMapMinus)
    private val btnDelete: View = root.findViewById(R.id.btnMapDelete)

    private var filter: MapFilter = MapFilter.ALL
    private var selected: PlaceItem? = null
    private var pendingCenterOnMe = false
    private var mapResumed = false

    init {
        configureOsmdroid()
        buildLegend()
        setupMap()
        setupListeners()
    }

    private fun configureOsmdroid() {
        configureOsmdroid(activity)
    }

    private fun setupMap() {
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.setTilesScaledToDpi(true)
        mapView.minZoomLevel = 5.0
        mapView.maxZoomLevel = 19.0
        mapView.controller.setZoom(7.3)
        mapView.controller.setCenter(GeoPoint(36.35, 127.85))
    }

    private fun setupListeners() {
        chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            filter = when (id) {
                R.id.chipFilterOfficial -> MapFilter.OFFICIAL
                R.id.chipFilterVisited -> MapFilter.VISITED
                R.id.chipFilterRevisit -> MapFilter.REVISIT
                R.id.chipFilterPopular -> MapFilter.POPULAR
                R.id.chipFilterCustom -> MapFilter.CUSTOM
                else -> MapFilter.ALL
            }
            renderMarkers()
        }

        activity.findViewById<View>(R.id.btnZoomSeoul).setOnClickListener {
            centerOn(37.5665, 126.9780, 12.0)
        }
        activity.findViewById<View>(R.id.btnZoomKorea).setOnClickListener {
            centerOn(36.35, 127.85, 7.3)
        }
        activity.findViewById<View>(R.id.btnZoomMe).setOnClickListener {
            val fix = currentFix()
            if (fix != null) {
                centerOn(fix.latitude, fix.longitude, 15.0)
            } else {
                pendingCenterOnMe = true
                onRequestLocation()
            }
        }
        activity.findViewById<View>(R.id.btnMapAddPlace).setOnClickListener { onAddCurrentPlace() }

        btnUseTag.setOnClickListener { selected?.let { onPickTag(it.name) } }
        btnPlus.setOnClickListener {
            val p = selected ?: return@setOnClickListener
            store.incrementVisit(p.name)
            onDataChanged()
            refresh()
        }
        btnMinus.setOnClickListener {
            val p = selected ?: return@setOnClickListener
            store.decrementVisit(p.name)
            onDataChanged()
            refresh()
        }
        btnDelete.setOnClickListener { confirmDeleteSelected() }
    }

    // ------------------------------------------------------------ lifecycle hooks

    fun onResume() {
        if (!mapResumed) {
            mapView.onResume()
            mapResumed = true
        }
        refresh()
    }

    fun onPause() {
        if (mapResumed) {
            mapView.onPause()
            mapResumed = false
        }
    }

    fun onDestroy() {
        runCatching { mapView.onDetach() }
    }

    /** 지도 탭이 보일 때 호출 — 최신 방문 기록·내 장소로 다시 그립니다. */
    fun onShown() {
        refresh()
    }

    fun onHidden() {
        // 지도 상태(중심·줌)는 그대로 유지합니다.
    }

    /** 현재 위치가 새로 확인되면 상세 카드 거리 갱신 + '내 위치' 대기 중이면 지도 중심 이동 */
    fun onFixUpdated(lat: Double, lng: Double) {
        if (pendingCenterOnMe) {
            pendingCenterOnMe = false
            centerOn(lat, lng, 15.0)
        }
        refresh()
    }

    /** 새로 저장한 내 장소로 지도 중심을 옮기고 상세 카드를 엽니다. */
    fun focusPlace(name: String) {
        val p = places().firstOrNull { it.name == name } ?: return
        selected = p
        if (p.hasCoordinates) centerOn(p.lat!!, p.lng!!, 15.5)
        refresh()
    }

    // ------------------------------------------------------------ rendering

    /** 지도·목록 공통 장소 목록 (공식 20 + 인기 15 + 내 장소) */
    fun places(): List<PlaceItem> {
        val list = ArrayList<PlaceItem>(Spots.ALL_PLACES.size + 4)
        Spots.ALL.forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.OFFICIAL)) }
        Spots.POPULAR.forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.POPULAR)) }
        store.getCustomSpots().forEach { list.add(PlaceItem(it.name, it.lat, it.lng, PlaceKind.CUSTOM)) }
        return list
    }

    private fun buildLegend() {
        val parts = listOf(
            "미방문" to colorUnvisited,
            "1회" to colorOnce,
            "재방문 2+" to colorRevisit,
            "인기" to colorPopular,
            "내 장소" to colorCustom
        )
        val sb = SpannableStringBuilder()
        parts.forEachIndexed { i, (label, color) ->
            if (i > 0) sb.append("   ")
            val start = sb.length
            sb.append("● ")
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append(label)
        }
        textLegend.text = sb
    }

    fun refresh() {
        renderMarkers()
        val sel = selected
        if (sel != null) {
            val fresh = places().firstOrNull { it.name == sel.name && it.kind == sel.kind }
            if (fresh != null) {
                selected = fresh
                showDetail(fresh)
            } else {
                selected = null
                detailCard.visibility = View.GONE
            }
        } else {
            detailCard.visibility = View.GONE
        }
    }

    private fun renderMarkers() {
        val records = store.allRecords()
        val all = places()
        val visible = all.filter { p ->
            if (!p.hasCoordinates) return@filter false
            val count = records[p.name]?.count ?: 0
            when (filter) {
                MapFilter.ALL -> true
                MapFilter.OFFICIAL -> p.kind == PlaceKind.OFFICIAL
                MapFilter.VISITED -> count >= 1
                MapFilter.REVISIT -> count >= 2
                MapFilter.POPULAR -> p.kind == PlaceKind.POPULAR
                MapFilter.CUSTOM -> p.kind == PlaceKind.CUSTOM
            }
        }
        val existing = mapView.overlays.filterIsInstance<Marker>()
        if (existing.isNotEmpty()) mapView.overlays.removeAll(existing)

        for (p in visible) {
            val count = records[p.name]?.count ?: 0
            val marker = Marker(mapView)
            marker.position = GeoPoint(p.lat!!, p.lng!!)
            marker.setIcon(makeMarkerIcon(p, count, p.name == selected?.name))
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            marker.title = p.name
            marker.setInfoWindow(null)
            marker.setPanToView(false)
            marker.setOnMarkerClickListener { _, _ ->
                select(p)
                true
            }
            mapView.overlays.add(marker)
        }
        mapView.invalidate()
        updateSummary(records)
    }

    private fun select(p: PlaceItem) {
        selected = p
        renderMarkers()
        showDetail(p)
    }

    private fun updateSummary(records: Map<String, VisitRecord> = store.allRecords()) {
        val done = officialNames.count { (records[it]?.count ?: 0) >= 1 }
        val total = records.values.sumOf { it.count }
        val customCount = store.getCustomSpots().size
        textSummary.text = "공식 ${done}/20 완료  ·  총 ${total}회 방문  ·  내 장소 ${customCount}곳"
    }

    private fun markerFill(p: PlaceItem, count: Int): Int = when {
        count >= 2 -> colorRevisit
        count == 1 -> colorOnce
        p.kind == PlaceKind.POPULAR -> colorPopular
        p.kind == PlaceKind.CUSTOM -> colorCustom
        else -> colorUnvisited
    }

    private fun markerRing(p: PlaceItem): Int = when (p.kind) {
        PlaceKind.POPULAR -> colorPopular
        PlaceKind.CUSTOM -> colorCustom
        else -> Color.WHITE
    }

    private fun makeMarkerIcon(p: PlaceItem, count: Int, highlight: Boolean): BitmapDrawable {
        val res = activity.resources
        val density = res.displayMetrics.density
        val baseDp = if (p.kind == PlaceKind.OFFICIAL) 26f else 24f
        val sizeDp = if (highlight) baseDp + 6f else baseDp
        val px = (sizeDp * density).toInt().coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        // 픽셀 크기를 그대로 dp 로 쓰도록 비트맵 밀도를 화면 밀도와 맞춥니다(BitmapDrawable 이 다시 확대하지 않게).
        bmp.density = res.displayMetrics.densityDpi
        val c = Canvas(bmp)
        val cx = px / 2f
        val cy = px / 2f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = markerFill(p, count) }
        val sw = if (highlight) 3.5f * density else 2.5f * density
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sw
            color = if (highlight) 0xFFC8FF3D.toInt() else markerRing(p)
        }
        val r = cx - sw
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, stroke)

        if (count >= 2) {
            val label = if (count > 99) "99+" else count.toString()
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF10131A.toInt()
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
                textSize = px * if (label.length >= 3) 0.30f else 0.44f
            }
            val y = cy - (tp.descent() + tp.ascent()) / 2f
            c.drawText(label, cx, y, tp)
        }
        return BitmapDrawable(res, bmp)
    }

    private fun showDetail(p: PlaceItem) {
        val rec = store.getRecord(p.name)
        val count = rec?.count ?: 0
        detailCard.visibility = View.VISIBLE
        textDetailName.text = p.name
        textDetailBadge.text = "[${p.kind.label}]"
        textDetailBadge.setTextColor(
            when (p.kind) {
                PlaceKind.OFFICIAL -> ContextCompat.getColor(activity, R.color.accent)
                PlaceKind.POPULAR -> colorPopular
                PlaceKind.CUSTOM -> colorCustom
            }
        )
        textDetailVisits.text = SpotStore.formatVisitDateTime(rec)
        textDetailVisits.setTextColor(
            when {
                count >= 2 -> colorRevisit
                count == 1 -> colorOnce
                else -> ContextCompat.getColor(activity, R.color.muted)
            }
        )
        val fix = currentFix()
        if (fix != null && p.hasCoordinates) {
            val d = Spots.distanceMeters(fix.latitude, fix.longitude, p.lat!!, p.lng!!)
            textDetailDistance.text = "📍 현재 위치에서 ${Spots.formatDistance(d)}"
            textDetailDistance.visibility = View.VISIBLE
        } else {
            textDetailDistance.visibility = View.GONE
        }
        btnMinus.visibility = if (count >= 1) View.VISIBLE else View.GONE
        btnDelete.visibility = if (p.kind == PlaceKind.CUSTOM) View.VISIBLE else View.GONE
    }

    private fun confirmDeleteSelected() {
        val p = selected ?: return
        if (p.kind != PlaceKind.CUSTOM) return
        MaterialAlertDialogBuilder(activity)
            .setTitle("내 장소 삭제")
            .setMessage("'${p.name}'을(를) 내 장소 목록에서 삭제할까요?\n방문 기록도 함께 지워집니다.")
            .setPositiveButton("삭제") { _, _ ->
                store.removeCustomSpot(p.name)
                store.clearVisit(p.name)
                selected = null
                onDataChanged()
                refresh()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun centerOn(lat: Double, lng: Double, zoom: Double) {
        mapView.controller.setZoom(zoom)
        mapView.controller.setCenter(GeoPoint(lat, lng))
    }

    companion object {
        /**
         * OSM 타일 서버는 앱 식별 User-Agent 를 요구합니다(없으면 403/차단). 캐시는 앱 cacheDir 를 써서
         * Android 10+ 에서 저장소 권한 없이 동작하게 합니다.
         * MapView 가 인플레이트되기 전에 호출해야 타일 캐시 경로가 확실히 잡힙니다.
         */
        fun configureOsmdroid(context: android.content.Context) {
            val cfg = Configuration.getInstance()
            cfg.userAgentValue = context.packageName
            val base = File(context.cacheDir, "osmdroid").apply { mkdirs() }
            cfg.osmdroidBasePath = base
            cfg.osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
        }
    }
}
