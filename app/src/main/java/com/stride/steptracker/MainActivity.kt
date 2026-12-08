package com.stride.steptracker

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.stride.steptracker.data.StrideDatabase
import com.stride.steptracker.data.AppSettingEntity
import com.stride.steptracker.data.importLegacyPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences(StepTrackingService.PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StrideApp() }
    }

    @Composable
    private fun StrideApp() {
        var dark by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
        var selectedDate by remember { mutableStateOf(Calendar.getInstance().timeInMillis) }
        var milestoneEnabled by remember { mutableStateOf(prefs.getBoolean(StepTrackingService.KEY_MILESTONES_ENABLED, true)) }
        var milestoneInterval by remember { mutableIntStateOf(prefs.getInt(StepTrackingService.KEY_MILESTONE_INTERVAL, 5000)) }
        val colors = if (dark) darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF72D5B0),
            onPrimary = androidx.compose.ui.graphics.Color(0xFF073B2D),
            background = androidx.compose.ui.graphics.Color(0xFF101915),
            surface = androidx.compose.ui.graphics.Color(0xFF1A2721),
            surfaceVariant = androidx.compose.ui.graphics.Color(0xFF26372F),
            onSurface = androidx.compose.ui.graphics.Color(0xFFE8F1EB),
            onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFB7C8BE)
        ) else lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF167D61),
            onPrimary = androidx.compose.ui.graphics.Color.White,
            background = androidx.compose.ui.graphics.Color(0xFFF5F7F5),
            surface = androidx.compose.ui.graphics.Color.White,
            surfaceVariant = androidx.compose.ui.graphics.Color(0xFFF1F6F2),
            onSurface = androidx.compose.ui.graphics.Color(0xFF17231E),
            onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF65756C)
        )
        MaterialTheme(colorScheme = colors) {
            var steps by remember { mutableLongStateOf(todaySteps()) }
            var history by remember { mutableStateOf(lastDays(30)) }
            var selectedTotal by remember { mutableLongStateOf(0L) }
            var selectedHourly by remember { mutableStateOf(List(24) { 0L }) }
            val database = remember { StrideDatabase.get(this@MainActivity) }
            var goal by remember { mutableIntStateOf(prefs.getInt(StepTrackingService.KEY_GOAL, StepTrackingService.DEFAULT_GOAL)) }
            var range by remember { mutableStateOf("Week") }
            var sensorAvailable by remember { mutableStateOf(hasStepSensor()) }
            var healthStatus by remember { mutableStateOf("Not connected") }
            var healthDay by remember { mutableStateOf<HealthConnectDay?>(null) }
            val healthRepository = remember { HealthConnectRepository(this@MainActivity) }
            val coroutineScope = rememberCoroutineScope()
            val healthPermissionLauncher = rememberLauncherForActivityResult(
                PermissionController.createRequestPermissionResultContract()
            ) { granted ->
                if (healthRepository.readStepsPermission in granted) {
                    healthStatus = "Connected — read access granted"
                    coroutineScope.launch { healthDay = healthRepository.readDay(selectedDate) }
                } else {
                    healthStatus = "Permission not granted"
                }
            }
            val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                val activityGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    result[Manifest.permission.ACTIVITY_RECOGNITION] == true ||
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
                if (activityGranted) startTracking() else sensorAvailable = false
            }

            LaunchedEffect(Unit) {
                // Import existing SharedPreferences history before starting the new Room-backed tracker.
                database.importLegacyPreferences(this@MainActivity)
                val missing = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.ACTIVITY_RECOGNITION)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray()) else startTracking()
            }
            LaunchedEffect(Unit) {
                while (true) {
                    val dao = database.dao()
                    steps = dao.dailySteps(dateKey(0)) ?: 0L
                    history = (29 downTo 0).map { offset -> dao.dailySteps(dateKey(offset)) ?: 0L }
                    delay(1500)
                }
            }
            LaunchedEffect(selectedDate) {
                val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(selectedDate))
                while (true) {
                    val dao = database.dao()
                    selectedTotal = dao.dailySteps(key) ?: 0L
                    selectedHourly = (0..23).map { hour -> dao.hourlySteps(key, hour) ?: 0L }
                    delay(1500)
                }
            }
            LaunchedEffect(selectedDate, healthStatus) {
                if (healthStatus.startsWith("Connected")) {
                    healthDay = runCatching { healthRepository.readDay(selectedDate) }.getOrNull()
                }
            }

            Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column {
                                Text("Stride", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                Text("A little progress every day", color = MaterialTheme.colorScheme.onSurface.copy(alpha = .58f), fontSize = 13.sp)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = {
                                    dark = !dark
                                    prefs.edit().putBoolean("dark_mode", dark).apply()
                                    coroutineScope.launch { database.dao().saveSetting(AppSettingEntity("dark_mode", if (dark) 1L else 0L)) }
                                }) { Text(if (dark) "Light" else "Dark", fontSize = 12.sp) }
                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = .10f)) {
                                    Text("NO ADS", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp))
                                }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("TODAY'S STEPS", fontSize = 12.sp, letterSpacing = 1.4.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f), fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(18.dp))
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(210.dp)) {
                                    Canvas(Modifier.fillMaxSize()) {
                                        val stroke = 13.dp.toPx()
                                        drawArc(color = androidx.compose.ui.graphics.Color(0xFFE7EEE9), startAngle = -90f, sweepAngle = 360f, useCenter = false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round))
                                        drawArc(color = androidx.compose.ui.graphics.Color(0xFF167D61), startAngle = -90f, sweepAngle = (steps.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f, useCenter = false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round))
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(steps.pretty(), fontSize = 36.sp, fontWeight = FontWeight.Bold)
                                        Text("of ${goal.pretty()}", color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f), fontSize = 14.sp)
                                        Text("steps", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Text("${((steps.toFloat() / goal) * 100).roundToInt()}% of your daily goal", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(18.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MetricCard("DISTANCE", "${(steps * 0.0007).format1()} km", Modifier.weight(1f))
                                    MetricCard("CALORIES", "${(steps * 0.04).roundToInt()} kcal", Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Your activity", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            SingleChoiceSegmentedButtonRow {
                                listOf("Week", "Month").forEachIndexed { index, label ->
                                    SegmentedButton(selected = range == label, onClick = { range = label }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(label, fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    item {
                        val values = if (range == "Week") history.takeLast(7) else history
                        val maxValue = maxOf(goal.toLong(), values.maxOrNull() ?: goal.toLong(), 1L)
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text(if (range == "Week") "LAST 7 DAYS" else "LAST 30 DAYS", fontSize = 11.sp, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f), fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(14.dp))
                                if (range == "Week") WeeklyBars(values, maxValue) else MonthlyBars(values, maxValue)
                                Spacer(Modifier.height(14.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f))
                                Spacer(Modifier.height(12.dp))
                                val total = values.sum()
                                val avg = if (values.isNotEmpty()) total / values.size else 0L
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    SummaryStat("TOTAL", total.pretty())
                                    SummaryStat("DAILY AVG", avg.pretty())
                                    SummaryStat("GOAL DAYS", "${values.count { it >= goal }}")
                                }
                                Spacer(Modifier.height(18.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f))
                                Spacer(Modifier.height(12.dp))
                                Text("DAILY BREAKDOWN", fontSize = 11.sp, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f), fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(6.dp))
                                values.forEachIndexed { index, daySteps ->
                                    val daysAgo = values.size - 1 - index
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(dayLabel(daysAgo), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                            Text(if (daysAgo == 0) "Today" else if (daysAgo == 1) "Yesterday" else " ", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .45f))
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("${daySteps.pretty()} steps", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            if (daySteps >= goal) {
                                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = .12f)) {
                                                    Text("GOAL", modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), fontSize = 9.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                    if (index != values.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .05f))
                                }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text("Calendar history", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                        Text(SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault()).format(Date(selectedDate)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
                                    }
                                    TextButton(onClick = {
                                        val c = Calendar.getInstance().apply { timeInMillis = selectedDate }
                                        DatePickerDialog(this@MainActivity, { _, year, month, day ->
                                            selectedDate = Calendar.getInstance().apply { set(year, month, day, 12, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
                                        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
                                            datePicker.maxDate = System.currentTimeMillis()
                                            show()
                                        }
                                    }) { Text("Choose date") }
                                }
                                Text(selectedTotal.pretty() + " steps", fontSize = 25.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(14.dp))
                                Text("HOURLY ACTIVITY", fontSize = 10.sp, letterSpacing = 1.1.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f), fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                HourlyBars(selectedHourly)
                                Spacer(Modifier.height(5.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("12 AM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                    Text("6 AM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                    Text("12 PM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                    Text("6 PM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                    Text("11 PM", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = { selectedDate = Calendar.getInstance().apply { timeInMillis = selectedDate; add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis }) { Text("← Previous day") }
                                    TextButton(onClick = { selectedDate = Calendar.getInstance().apply { timeInMillis = selectedDate; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis.coerceAtMost(System.currentTimeMillis()) }) { Text("Next day →") }
                                }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("Health Connect", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("Read step totals and hourly activity from Health Connect. These totals are shown separately from Stride's phone-sensor count to prevent double-counting.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
                                Spacer(Modifier.height(8.dp))
                                Text(healthStatus, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = {
                                    when (HealthConnectClient.getSdkStatus(this@MainActivity)) {
                                        HealthConnectClient.SDK_AVAILABLE -> coroutineScope.launch {
                                            try {
                                                if (healthRepository.hasPermission()) {
                                                    healthStatus = "Connected — read access granted"
                                                    healthDay = healthRepository.readDay(selectedDate)
                                                } else {
                                                    healthPermissionLauncher.launch(setOf(healthRepository.readStepsPermission))
                                                }
                                            } catch (error: Exception) {
                                                healthStatus = "Unable to read Health Connect: ${error.message ?: "try again"}"
                                            }
                                        }
                                        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> healthStatus = "Please install or update Health Connect"
                                        else -> healthStatus = "Health Connect is not available on this device"
                                    }
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (healthStatus.startsWith("Connected")) "Refresh Health Connect" else "Connect Health Connect")
                                }
                                healthDay?.let { day ->
                                    Spacer(Modifier.height(8.dp))
                                    Text("${day.total.pretty()} Health Connect steps", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(8.dp))
                                    HourlyBars(day.hourly)
                                }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(18.dp)) {
                                Text("Notifications", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Step milestones", fontSize = 14.sp)
                                        Text("Notify when you reach a step milestone", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
                                    }
                                    Switch(checked = milestoneEnabled, onCheckedChange = {
                                        milestoneEnabled = it
                                        prefs.edit().putBoolean(StepTrackingService.KEY_MILESTONES_ENABLED, it).apply()
                                        coroutineScope.launch { database.dao().saveSetting(AppSettingEntity(StepTrackingService.KEY_MILESTONES_ENABLED, if (it) 1L else 0L)) }
                                    })
                                }
                                Text("Milestone interval: ${milestoneInterval.pretty()} steps", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Slider(value = milestoneInterval.toFloat(), onValueChange = { milestoneInterval = (it / 1000f).roundToInt() * 1000 }, valueRange = 1000f..10000f, steps = 8, onValueChangeFinished = {
                                    prefs.edit().putInt(StepTrackingService.KEY_MILESTONE_INTERVAL, milestoneInterval).apply()
                                    coroutineScope.launch { database.dao().saveSetting(AppSettingEntity(StepTrackingService.KEY_MILESTONE_INTERVAL, milestoneInterval.toLong())) }
                                }, enabled = milestoneEnabled)
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(18.dp)) {
                                Text("Daily step goal", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text("Make your target work for you", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
                                Spacer(Modifier.height(10.dp))
                                Text(goal.pretty(), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Slider(value = goal.toFloat(), onValueChange = { goal = (it / 500f).roundToInt() * 500 }, valueRange = 2000f..20000f, steps = 35, onValueChangeFinished = {
                                    prefs.edit().putInt(StepTrackingService.KEY_GOAL, goal).apply()
                                    coroutineScope.launch { database.dao().saveSetting(AppSettingEntity(StepTrackingService.KEY_GOAL, goal.toLong())) }
                                })
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("2,000", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                    Text("20,000", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
                                }
                            }
                        }
                    }
                    item {
                        if (!sensorAvailable) {
                            Text("This phone doesn't currently report a step-counter sensor. Step tracking may not be available on this device.", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        } else {
                            Text("Your steps stay on this device. Stride does not use an account, analytics, ads or internet access.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    private fun startTracking() {
        if (!hasStepSensor()) return
        val intent = Intent(this, StepTrackingService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun hasStepSensor(): Boolean = (getSystemService(SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    private fun todaySteps(): Long = prefs.getLong("steps_${dateKey(0)}", 0L)

    private fun lastDays(count: Int): List<Long> = (count - 1 downTo 0).map { offset -> prefs.getLong("steps_${dateKey(offset)}", 0L) }

    private fun dateKey(daysAgo: Int): String {
        val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calendar.time)
    }

    private fun dayLabel(daysAgo: Int): String {
        val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
        return SimpleDateFormat("EEE, dd MMM", Locale.getDefault()).format(calendar.time)
    }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(14.dp)) {
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Spacer(Modifier.height(5.dp))
            Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column {
        Text(label, fontSize = 9.sp, letterSpacing = .8.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f), fontWeight = FontWeight.Bold)
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WeeklyBars(values: List<Long>, maxValue: Long) {
    Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { index, value ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth(.65f).fillMaxHeight((value.toFloat() / maxValue).coerceIn(.025f, 1f)).background(if (index == values.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = .35f), RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp)))
                }
                Spacer(Modifier.height(7.dp))
                val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -(values.size - 1 - index)) }
                val labels = listOf("S", "M", "T", "W", "T", "F", "S")
                Text(labels[calendar.get(Calendar.DAY_OF_WEEK) - 1], fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
            }
        }
    }
}

@Composable
private fun MonthlyBars(values: List<Long>, maxValue: Long) {
    Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { index, value ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight((value.toFloat() / maxValue).coerceIn(.015f, 1f)).background(if (index == values.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = .35f), RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("30 days ago", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
        Text("Today", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f))
    }
}

@Composable
private fun HourlyBars(values: List<Long>) {
    val maxValue = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().height(105.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        values.forEach { value ->
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                if (value > 0L) Box(
                    Modifier.fillMaxWidth().fillMaxHeight((value.toFloat() / maxValue).coerceIn(.04f, 1f))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = .78f), RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                )
            }
        }
    }
}

private fun Long.pretty(): String = String.format(Locale.US, "%,d", this)
private fun Int.pretty(): String = String.format(Locale.US, "%,d", this)
private fun Double.format1(): String = String.format(Locale.US, "%.1f", this)
