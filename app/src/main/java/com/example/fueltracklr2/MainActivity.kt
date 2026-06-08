package com.example.fueltracklr2

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity(), LocationListener {

    companion object {
        private const val REQUEST_LOCATION = 2601
        private const val PREFS = "fuel_track_lr2_prefs"
        private const val KEY_CONSUMPTION = "consumption"
        private const val KEY_PRICE = "price"
        private const val KEY_LOGS = "logs"
        private const val MAX_LOGS = 20
    }

    private enum class RouteSelectMode {
        NONE,
        FROM_CURRENT_TO_POINT,
        CUSTOM_START_FINISH
    }

    private lateinit var mapView: MapView
    private lateinit var locationManager: LocationManager

    private lateinit var bottomScroll: ScrollView
    private lateinit var openPanelButton: Button
    private lateinit var statusText: TextView
    private lateinit var distanceText: TextView
    private lateinit var speedText: TextView
    private lateinit var fuelText: TextView
    private lateinit var priceText: TextView

    private lateinit var routeStatusText: TextView
    private lateinit var routeTypeText: TextView
    private lateinit var routeDistanceText: TextView
    private lateinit var routeFuelText: TextView
    private lateinit var routeCostText: TextView

    private lateinit var consumptionEdit: EditText
    private lateinit var fuelPriceEdit: EditText
    private lateinit var startButton: Button
    private lateinit var stopButton: Button

    private val trackPoints = mutableListOf<GeoPoint>()
    private val plannedPoints = mutableListOf<GeoPoint>()

    private lateinit var trackLine: Polyline
    private lateinit var plannedLine: Polyline
    private var startMarker: Marker? = null
    private var finishMarker: Marker? = null
    private var plannedStartMarker: Marker? = null
    private var plannedFinishMarker: Marker? = null
    private var currentMarker: Marker? = null

    private var lastLocation: Location? = null
    private var lastAcceptedTime = 0L
    private var totalDistanceM = 0.0
    private var currentSpeedKmh = 0.0
    private var tripStartTime = 0L
    private var tripActive = false

    private var routeSelectMode = RouteSelectMode.NONE
    private var plannedStart: GeoPoint? = null
    private var plannedFinish: GeoPoint? = null

    private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().userAgentValue = packageName
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        buildUi()
        initMap()
        loadFuelSettings()
        requestLocationIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
        startLocationUpdatesIfAllowed()
    }

    override fun onPause() {
        try {
            locationManager.removeUpdates(this)
        } catch (_: Exception) {
        }
        mapView.onPause()
        super.onPause()
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFFEAF4F6.toInt())

        mapView = MapView(this)
        root.addView(
            mapView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val sidePanel = LinearLayout(this)
        sidePanel.orientation = LinearLayout.VERTICAL
        sidePanel.gravity = Gravity.CENTER
        sidePanel.setPadding(0, dp(8), dp(10), 0)

        val myButton = floatingButton("⌖")
        myButton.setOnClickListener { centerOnCurrentLocation() }
        sidePanel.addView(myButton, squareParams(54, 0))

        val clearButton = floatingButton("×")
        clearButton.setOnClickListener { clearMapData() }
        sidePanel.addView(clearButton, squareParams(54, 10))

        val sideLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.END or Gravity.TOP
        )
        sideLp.topMargin = dp(26)
        root.addView(sidePanel, sideLp)

        openPanelButton = Button(this).apply {
            text = "▴"
            textSize = 24f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = rounded(0xFF0B2636.toInt(), dp(24), 0xFF0B2636.toInt(), 0)
            elevation = dp(8).toFloat()
            visibility = View.GONE
            setOnClickListener { setPanelCollapsed(false) }
        }

        val openLp = FrameLayout.LayoutParams(dp(72), dp(48), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        openLp.bottomMargin = dp(14)
        root.addView(openPanelButton, openLp)

        bottomScroll = ScrollView(this).apply {
            isFillViewport = false
            setPadding(dp(12), 0, dp(12), dp(12))
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }

        val bottomCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(14))
            background = rounded(0xFAFFFFFF.toInt(), dp(26), 0xFFD6E4EA.toInt(), 1)
            elevation = dp(5).toFloat()
        }
        bottomScroll.addView(
            bottomCard,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val handle = TextView(this).apply {
            text = "—"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(0xFF9FB2BC.toInt())
            setOnClickListener { setPanelCollapsed(true) }
        }
        bottomCard.addView(handle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(30)))

        statusText = text("GPS ожидает разрешение", 13, 0xFF516974.toInt(), true).apply {
            gravity = Gravity.CENTER
        }
        bottomCard.addView(statusText)

        addSectionTitle(bottomCard, "Поездка")
        addTripStats(bottomCard)

        val buttonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomCard.addView(buttonRow, topLp(10))

        startButton = actionButton("Старт", true)
        startButton.setOnClickListener { startTrip() }
        stopButton = actionButton("Стоп", false)
        stopButton.setOnClickListener { stopTrip() }

        buttonRow.addView(startButton, weightLp(1f, 0, 0, 5, 0))
        buttonRow.addView(stopButton, weightLp(1f, 5, 0, 0, 0))

        addSectionTitle(bottomCard, "Маршрут")

        val routeButton = actionButton("Выберите маршрут", true)
        routeButton.setOnClickListener { showRouteChoiceDialog() }
        bottomCard.addView(routeButton, topLp(8))

        routeStatusText = text(
            "Выберите режим маршрута. Для выбора точки используйте долгий тап по карте.",
            13,
            0xFF516974.toInt(),
            false
        ).apply { gravity = Gravity.CENTER }
        bottomCard.addView(routeStatusText, topLp(8))

        addRoutePreview(bottomCard)

        addSectionTitle(bottomCard, "Расход и цена")
        addFuelSettings(bottomCard)

        addSectionTitle(bottomCard, "Журнал")
        val utilityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bottomCard.addView(utilityRow, topLp(8))

        val journalButton = outlineButton("Открыть журнал")
        journalButton.setOnClickListener { showLogsDialog() }

        val collapseButton = outlineButton("Свернуть")
        collapseButton.setOnClickListener { setPanelCollapsed(true) }

        utilityRow.addView(journalButton, weightLp(1f, 0, 0, 5, 0))
        utilityRow.addView(collapseButton, weightLp(1f, 5, 0, 0, 0))

        val screenHeight = resources.displayMetrics.heightPixels
        val bottomLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            (screenHeight * 0.50f).roundToInt(),
            Gravity.BOTTOM
        )
        root.addView(bottomScroll, bottomLp)

        setContentView(root)
    }

    private fun addTripStats(parent: LinearLayout) {
        val statsGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        parent.addView(statsGrid, topLp(8))

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsGrid.addView(row1)

        distanceText = metricCard("0,00 км", "Дистанция")
        speedText = metricCard("0 км/ч", "Средняя")
        row1.addView(distanceText, weightLp(1f, 0, 0, 5, 0))
        row1.addView(speedText, weightLp(1f, 5, 0, 0, 0))

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        statsGrid.addView(row2, topLp(8))

        fuelText = metricCard("0,00 л", "Топливо")
        priceText = metricCard("0 ₽", "Стоимость")
        row2.addView(fuelText, weightLp(1f, 0, 0, 5, 0))
        row2.addView(priceText, weightLp(1f, 5, 0, 0, 0))
    }

    private fun addRoutePreview(parent: LinearLayout) {
        val routeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(0xFFFFFFFF.toInt(), dp(20), 0xFFD3E0E6.toInt(), 1)
        }
        parent.addView(routeBox, topLp(10))

        routeTypeText = text("Маршрут не выбран", 16, 0xFF0B2636.toInt(), true).apply {
            gravity = Gravity.CENTER
        }
        routeBox.addView(routeTypeText)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        routeBox.addView(row, topLp(10))

        routeDistanceText = compactRouteMetric("—", "км")
        routeFuelText = compactRouteMetric("—", "л")
        routeCostText = compactRouteMetric("—", "₽")

        row.addView(routeDistanceText, weightLp(1f, 0, 0, 4, 0))
        row.addView(routeFuelText, weightLp(1f, 4, 0, 4, 0))
        row.addView(routeCostText, weightLp(1f, 4, 0, 0, 0))
    }

    private fun addFuelSettings(parent: LinearLayout) {
        val settingsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        parent.addView(settingsRow, topLp(8))

        consumptionEdit = smallEdit("8.5")
        fuelPriceEdit = smallEdit("58")
        val saveButton = actionButton("OK", true)
        saveButton.setOnClickListener { saveFuelSettings() }

        settingsRow.addView(labelBox("л/100 км", consumptionEdit), weightLp(1f, 0, 0, 4, 0))
        settingsRow.addView(labelBox("₽/л", fuelPriceEdit), weightLp(1f, 4, 0, 4, 0))
        settingsRow.addView(saveButton, weightLp(0.65f, 4, 0, 0, 0))
    }

    private fun addSectionTitle(parent: LinearLayout, title: String) {
        parent.addView(text(title, 19, 0xFF0B2636.toInt(), true), topLp(14))
    }

    private fun initMap() {
        mapView.setTileSource(TileSourceFactory.MAPNIK)
        mapView.setMultiTouchControls(true)
        mapView.setBuiltInZoomControls(false)
        mapView.controller.setZoom(15.0)
        mapView.controller.setCenter(GeoPoint(54.7351, 55.9587))

        trackLine = Polyline().apply {
            outlinePaint.color = 0xFF0B4F6C.toInt()
            outlinePaint.strokeWidth = dp(6).toFloat()
        }
        mapView.overlays.add(trackLine)

        plannedLine = Polyline().apply {
            outlinePaint.color = 0xFF0B2636.toInt()
            outlinePaint.strokeWidth = dp(5).toFloat()
        }
        mapView.overlays.add(plannedLine)

        val receiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false

            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null && routeSelectMode != RouteSelectMode.NONE) {
                    handlePlanPoint(p)
                    return true
                }
                return false
            }
        }
        mapView.overlays.add(MapEventsOverlay(receiver))
    }

    private fun requestLocationIfNeeded() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                REQUEST_LOCATION
            )
        } else {
            startLocationUpdatesIfAllowed()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdatesIfAllowed()
            statusText.text = "GPS активен. Можно начинать поездку."
        } else {
            statusText.text = "Геолокация не разрешена. Карта работает, но трек не пишется."
        }
    }

    private fun startLocationUpdatesIfAllowed() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 3f, this)
        } catch (_: Exception) {
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2500L, 5f, this)
        } catch (_: Exception) {
        }
        val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        if (last != null) updateCurrentMarker(last)
    }

    override fun onLocationChanged(location: Location) {
        updateCurrentMarker(location)
        if (!tripActive) return
        if (location.accuracy > 65f) {
            statusText.text = "GPS-точка пропущена: низкая точность ${location.accuracy.roundToInt()} м"
            return
        }

        val previous = lastLocation
        if (previous == null) {
            acceptTripPoint(location, 0.0)
            return
        }

        val deltaM = previous.distanceTo(location).toDouble()
        val deltaTimeSec = max(1.0, (location.time - lastAcceptedTime) / 1000.0)
        val instantSpeedKmh = if (location.hasSpeed()) location.speed * 3.6 else deltaM / deltaTimeSec * 3.6

        if (deltaM < 2.0) return
        if (instantSpeedKmh > 180.0) {
            statusText.text = "GPS-точка пропущена: скачок координат"
            return
        }

        acceptTripPoint(location, deltaM)
        currentSpeedKmh = instantSpeedKmh
    }

    private fun acceptTripPoint(location: Location, deltaM: Double) {
        val point = GeoPoint(location.latitude, location.longitude)
        trackPoints.add(point)
        if (deltaM > 0) totalDistanceM += deltaM
        lastLocation = Location(location)
        lastAcceptedTime = location.time
        trackLine.setPoints(trackPoints)
        mapView.invalidate()
        updateStats()
    }

    override fun onProviderEnabled(provider: String) {
        statusText.text = "Источник геолокации включён: $provider"
    }

    override fun onProviderDisabled(provider: String) {
        statusText.text = "Источник геолокации выключен: $provider"
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
    }

    private fun startTrip() {
        if (tripActive) return
        routeSelectMode = RouteSelectMode.NONE
        trackPoints.clear()
        trackLine.setPoints(trackPoints)
        totalDistanceM = 0.0
        currentSpeedKmh = 0.0
        lastLocation = null
        tripStartTime = System.currentTimeMillis()
        lastAcceptedTime = tripStartTime
        tripActive = true
        removeMarker(startMarker)
        removeMarker(finishMarker)
        val point = currentMarker?.position
        if (point != null) {
            startMarker = addMarker(point, "Старт поездки", 0xFF0B4F6C.toInt())
            mapView.controller.animateTo(point)
        }
        statusText.text = "Поездка активна. GPS-трек записывается."
        updateStats()
    }

    private fun stopTrip() {
        if (!tripActive) {
            statusText.text = "Поездка не запущена."
            return
        }
        tripActive = false
        val endPoint = trackPoints.lastOrNull() ?: currentMarker?.position
        if (endPoint != null) finishMarker = addMarker(endPoint, "Финиш поездки", 0xFF4B5563.toInt())

        val km = totalDistanceM / 1000.0
        val fuel = fuelLiters(km)
        val cost = fuel * fuelPrice()
        val avg = averageSpeedKmh()
        val log = "${dateFormat.format(Date())} — ${fmt(km)} км · ${fmt(avg)} км/ч · ${fmt(fuel)} л · ${fmt(cost)} ₽"
        addLog(log)
        statusText.text = "Поездка завершена и сохранена в журнал."
        updateStats()
    }

    private fun showRouteChoiceDialog() {
        val variants = arrayOf(
            "От моей локации до точки",
            "Поставить старт и финиш самому"
        )

        AlertDialog.Builder(this)
            .setTitle("Выберите маршрут")
            .setItems(variants) { _, which ->
                when (which) {
                    0 -> startRouteFromCurrentLocation()
                    1 -> startCustomRouteSelection()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun startRouteFromCurrentLocation() {
        val current = currentMarker?.position
        if (current == null) {
            Toast.makeText(this, "Сначала дождитесь текущей геолокации", Toast.LENGTH_LONG).show()
            statusText.text = "Текущая локация ещё не получена."
            return
        }

        preparePlannedRoute()
        routeSelectMode = RouteSelectMode.FROM_CURRENT_TO_POINT
        plannedStart = current
        plannedStartMarker = addMarker(current, "Старт от моей локации", 0xFF0B4F6C.toInt())
        routeStatusText.text = "Долгим нажатием по карте выберите конечную точку."
        routeTypeText.text = "Ожидание финиша"
        resetRoutePreview()
        Toast.makeText(this, "Долгий тап по карте — выбрать финиш", Toast.LENGTH_SHORT).show()
    }

    private fun startCustomRouteSelection() {
        preparePlannedRoute()
        routeSelectMode = RouteSelectMode.CUSTOM_START_FINISH
        routeStatusText.text = "Долгий тап по карте: сначала старт, затем финиш."
        routeTypeText.text = "Ожидание старта"
        resetRoutePreview()
        Toast.makeText(this, "Долгий тап по карте — поставить старт", Toast.LENGTH_SHORT).show()
    }

    private fun preparePlannedRoute() {
        plannedStart = null
        plannedFinish = null
        plannedPoints.clear()
        plannedLine.setPoints(plannedPoints)
        removeMarker(plannedStartMarker)
        removeMarker(plannedFinishMarker)
        plannedStartMarker = null
        plannedFinishMarker = null
        mapView.invalidate()
    }

    private fun handlePlanPoint(point: GeoPoint) {
        when (routeSelectMode) {
            RouteSelectMode.FROM_CURRENT_TO_POINT -> {
                val start = plannedStart ?: currentMarker?.position
                if (start == null) {
                    Toast.makeText(this, "Текущая локация не найдена", Toast.LENGTH_SHORT).show()
                    return
                }
                plannedStart = start
                plannedFinish = point
                removeMarker(plannedFinishMarker)
                plannedFinishMarker = addMarker(point, "Плановый финиш", 0xFF4B5563.toInt())
                routeStatusText.text = "Строю маршрут до выбранной точки..."
                routeTypeText.text = "Расчёт маршрута"
                fetchRoute(start, point)
            }

            RouteSelectMode.CUSTOM_START_FINISH -> {
                if (plannedStart == null) {
                    plannedStart = point
                    removeMarker(plannedStartMarker)
                    plannedStartMarker = addMarker(point, "Плановый старт", 0xFF0B4F6C.toInt())
                    routeStatusText.text = "Старт выбран. Теперь долгим нажатием поставьте финиш."
                    routeTypeText.text = "Ожидание финиша"
                    mapView.invalidate()
                    return
                }

                plannedFinish = point
                removeMarker(plannedFinishMarker)
                plannedFinishMarker = addMarker(point, "Плановый финиш", 0xFF4B5563.toInt())
                routeStatusText.text = "Строю маршрут..."
                routeTypeText.text = "Расчёт маршрута"
                val start = plannedStart ?: return
                fetchRoute(start, point)
            }

            RouteSelectMode.NONE -> {
                Toast.makeText(this, "Сначала нажмите «Выберите маршрут»", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun fetchRoute(start: GeoPoint, finish: GeoPoint) {
        Thread {
            try {
                val urlText = "https://router.project-osrm.org/route/v1/driving/" +
                        "${start.longitude},${start.latitude};${finish.longitude},${finish.latitude}" +
                        "?overview=full&geometries=geojson&alternatives=false&steps=false"

                val connection = URL(urlText).openConnection() as HttpURLConnection
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "FuelTrack-LR2-Android")
                connection.setRequestProperty("Accept", "application/json")

                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream.bufferedReader().use { it.readText() }

                if (code !in 200..299) {
                    throw IllegalStateException("OSRM code $code")
                }

                val json = JSONObject(body)
                val routes = json.getJSONArray("routes")
                if (routes.length() == 0) throw IllegalStateException("no routes")

                val route = routes.getJSONObject(0)
                val distanceM = route.getDouble("distance")
                val coords = route.getJSONObject("geometry").getJSONArray("coordinates")

                val points = mutableListOf<GeoPoint>()
                for (i in 0 until coords.length()) {
                    val pair = coords.getJSONArray(i)
                    points.add(GeoPoint(pair.getDouble(1), pair.getDouble(0)))
                }

                runOnUiThread { showPlannedRoute(points, distanceM, true) }
            } catch (_: Exception) {
                val fallbackPoints = listOf(start, finish)
                val fallbackDistance = straightDistance(start, finish)
                runOnUiThread {
                    showPlannedRoute(fallbackPoints, fallbackDistance, false)
                    Toast.makeText(
                        this,
                        "Маршрут по дорогам недоступен, показан прямой расчёт",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun showPlannedRoute(points: List<GeoPoint>, distanceM: Double, roadRoute: Boolean) {
        plannedPoints.clear()
        plannedPoints.addAll(points)
        plannedLine.setPoints(plannedPoints)
        mapView.invalidate()

        val km = distanceM / 1000.0
        val fuel = fuelLiters(km)
        val cost = fuel * fuelPrice()
        val routeType = if (roadRoute) "Маршрут по дорогам" else "Прямой расчёт"

        routeTypeText.text = routeType
        routeDistanceText.text = "${fmt(km)}\nкм"
        routeFuelText.text = "${fmt(fuel)}\nл"
        routeCostText.text = "${fmt(cost)}\n₽"
        routeStatusText.text = "Предварительный расчёт выполнен. Можно сравнить его с фактической поездкой."
    }

    private fun resetRoutePreview() {
        routeDistanceText.text = "—\nкм"
        routeFuelText.text = "—\nл"
        routeCostText.text = "—\n₽"
    }

    private fun updateCurrentMarker(location: Location) {
        val point = GeoPoint(location.latitude, location.longitude)
        if (currentMarker == null) {
            currentMarker = addMarker(point, "Текущая позиция", 0xFF0B2636.toInt())
        } else {
            currentMarker?.position = point
        }
        if (!tripActive) statusText.text = "GPS готов. Точность: ${location.accuracy.roundToInt()} м"
        mapView.invalidate()
    }

    private fun centerOnCurrentLocation() {
        val point = currentMarker?.position
        if (point != null) {
            mapView.controller.setZoom(16.5)
            mapView.controller.animateTo(point)
        } else {
            Toast.makeText(this, "Текущая локация ещё не получена", Toast.LENGTH_SHORT).show()
        }
    }

    private fun clearMapData() {
        tripActive = false
        routeSelectMode = RouteSelectMode.NONE
        trackPoints.clear()
        plannedPoints.clear()
        trackLine.setPoints(trackPoints)
        plannedLine.setPoints(plannedPoints)
        totalDistanceM = 0.0
        currentSpeedKmh = 0.0
        removeMarker(startMarker)
        removeMarker(finishMarker)
        removeMarker(plannedStartMarker)
        removeMarker(plannedFinishMarker)
        startMarker = null
        finishMarker = null
        plannedStartMarker = null
        plannedFinishMarker = null
        plannedStart = null
        plannedFinish = null
        routeStatusText.text = "Карта очищена. Можно выбрать маршрут или начать поездку."
        routeTypeText.text = "Маршрут не выбран"
        resetRoutePreview()
        statusText.text = "Данные маршрута очищены."
        updateStats()
        mapView.invalidate()
    }

    private fun setPanelCollapsed(collapsed: Boolean) {
        bottomScroll.visibility = if (collapsed) View.GONE else View.VISIBLE
        openPanelButton.visibility = if (collapsed) View.VISIBLE else View.GONE
    }

    private fun updateStats() {
        val km = totalDistanceM / 1000.0
        val fuel = fuelLiters(km)
        val cost = fuel * fuelPrice()
        val avgSpeed = averageSpeedKmh()
        distanceText.text = "${fmt(km)} км\nДистанция"
        speedText.text = "${fmt(avgSpeed)} км/ч\nСредняя"
        fuelText.text = "${fmt(fuel)} л\nТопливо"
        priceText.text = "${fmt(cost)} ₽\nСтоимость"
        startButton.isEnabled = !tripActive
        stopButton.isEnabled = tripActive
    }

    private fun averageSpeedKmh(): Double {
        val elapsedMs = if (tripStartTime > 0) System.currentTimeMillis() - tripStartTime else 0L
        val hours = elapsedMs / 3600000.0
        if (hours <= 0.0001) return currentSpeedKmh
        return (totalDistanceM / 1000.0) / hours
    }

    private fun fuelLiters(km: Double): Double = km * consumption() / 100.0

    private fun consumption(): Double = consumptionEdit.text.toString().replace(',', '.').toDoubleOrNull() ?: 8.5

    private fun fuelPrice(): Double = fuelPriceEdit.text.toString().replace(',', '.').toDoubleOrNull() ?: 58.0

    private fun loadFuelSettings() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        consumptionEdit.setText(prefs.getString(KEY_CONSUMPTION, "8.5"))
        fuelPriceEdit.setText(prefs.getString(KEY_PRICE, "58"))
        updateStats()
    }

    private fun saveFuelSettings() {
        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit()
            .putString(KEY_CONSUMPTION, consumptionEdit.text.toString())
            .putString(KEY_PRICE, fuelPriceEdit.text.toString())
            .apply()
        Toast.makeText(this, "Параметры топлива сохранены", Toast.LENGTH_SHORT).show()
        updateStats()
    }

    private fun addLog(value: String) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val list = (prefs.getString(KEY_LOGS, "") ?: "")
            .split("\n")
            .filter { it.isNotBlank() }
            .toMutableList()
        list.add(0, value)
        while (list.size > MAX_LOGS) list.removeAt(list.lastIndex)
        prefs.edit().putString(KEY_LOGS, list.joinToString("\n")).apply()
    }

    private fun showLogsDialog() {
        val list = (getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LOGS, "") ?: "")
            .split("\n")
            .filter { it.isNotBlank() }

        val message = if (list.isEmpty()) {
            "Журнал пока пуст. Завершите поездку, чтобы сохранить расчёт."
        } else {
            list.take(12).joinToString("\n\n")
        }

        AlertDialog.Builder(this)
            .setTitle("Журнал поездок")
            .setMessage(message)
            .setPositiveButton("Закрыть", null)
            .setNegativeButton("Очистить") { _, _ ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_LOGS).apply()
                Toast.makeText(this, "Журнал очищен", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun addMarker(point: GeoPoint, title: String, color: Int): Marker {
        val marker = Marker(mapView)
        marker.position = point
        marker.title = title
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        marker.icon = markerDrawable(color)
        mapView.overlays.add(marker)
        mapView.invalidate()
        return marker
    }

    private fun removeMarker(marker: Marker?) {
        if (marker != null) mapView.overlays.remove(marker)
    }

    private fun markerDrawable(color: Int): android.graphics.drawable.Drawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.OVAL
        d.setColor(color)
        d.setStroke(dp(3), Color.WHITE)
        d.setSize(dp(24), dp(24))
        return d
    }

    private fun straightDistance(a: GeoPoint, b: GeoPoint): Double {
        val result = FloatArray(1)
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, result)
        return result[0].toDouble()
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean): TextView {
        val tv = TextView(this)
        tv.text = value
        tv.textSize = size.toFloat()
        tv.setTextColor(color)
        tv.includeFontPadding = true
        if (bold) tv.typeface = Typeface.DEFAULT_BOLD
        return tv
    }

    private fun metricCard(value: String, label: String): TextView {
        val tv = text("$value\n$label", 13, 0xFF0B2636.toInt(), true)
        tv.setPadding(dp(8), dp(8), dp(8), dp(8))
        tv.gravity = Gravity.CENTER
        tv.background = rounded(0xFFFFFFFF.toInt(), dp(18), 0xFFD3E0E6.toInt(), 1)
        return tv
    }

    private fun compactRouteMetric(value: String, label: String): TextView {
        val tv = text("$value\n$label", 15, 0xFF0B2636.toInt(), true)
        tv.setPadding(dp(6), dp(8), dp(6), dp(8))
        tv.gravity = Gravity.CENTER
        tv.background = rounded(0xFFF5FAFC.toInt(), dp(16), 0xFFE1EAF0.toInt(), 1)
        return tv
    }

    private fun actionButton(value: String, primary: Boolean): Button {
        val b = Button(this)
        b.text = value
        b.textSize = 13f
        b.isAllCaps = false
        b.typeface = Typeface.DEFAULT_BOLD
        if (primary) {
            b.setTextColor(Color.WHITE)
            b.background = rounded(0xFF0B2636.toInt(), dp(16), 0xFF0B2636.toInt(), 1)
        } else {
            b.setTextColor(0xFF0B2636.toInt())
            b.background = rounded(0xFFFFFFFF.toInt(), dp(16), 0xFFB7CBD3.toInt(), 1)
        }
        b.minHeight = dp(46)
        return b
    }

    private fun outlineButton(value: String): Button {
        val b = Button(this)
        b.text = value
        b.textSize = 13f
        b.isAllCaps = false
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(0xFF0B2636.toInt())
        b.background = rounded(Color.WHITE, dp(16), 0xFFD3E0E6.toInt(), 1)
        b.minHeight = dp(46)
        return b
    }

    private fun floatingButton(value: String): Button {
        val b = Button(this)
        b.text = value
        b.textSize = 21f
        b.isAllCaps = false
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(0xFF0B2636.toInt())
        b.background = rounded(0xF8FFFFFF.toInt(), dp(18), 0xFFD3E0E6.toInt(), 1)
        b.elevation = dp(5).toFloat()
        return b
    }

    private fun smallEdit(value: String): EditText {
        val e = EditText(this)
        e.setText(value)
        e.textSize = 14f
        e.setTextColor(0xFF0B2636.toInt())
        e.gravity = Gravity.CENTER
        e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        e.background = rounded(0xFFFFFFFF.toInt(), dp(14), 0xFFD3E0E6.toInt(), 1)
        e.setPadding(dp(4), 0, dp(4), 0)
        return e
    }

    private fun labelBox(label: String, editText: EditText): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val labelView = text(label, 12, 0xFF516974.toInt(), true)
        labelView.gravity = Gravity.CENTER
        box.addView(editText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        box.addView(labelView, topLp(3))
        return box
    }

    private fun rounded(color: Int, radius: Int, strokeColor: Int, strokeWidth: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.setColor(color)
        d.cornerRadius = radius.toFloat()
        if (strokeWidth > 0) d.setStroke(strokeWidth, strokeColor)
        return d
    }

    private fun squareParams(size: Int, top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(dp(size), dp(size))
        lp.topMargin = dp(top)
        return lp
    }

    private fun topLp(top: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = dp(top)
        return lp
    }

    private fun weightLp(weight: Float, left: Int, top: Int, right: Int, bottom: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom))
        return lp
    }

    private fun fmt(value: Double): String = String.format(Locale.getDefault(), "%.2f", value)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
