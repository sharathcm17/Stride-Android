package com.stride.steptracker

import android.Manifest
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
        var dark by remember { mutableStateOf(false) }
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
            var goal by remember { mutableIntStateOf(prefs.getInt(StepTrackingService.KEY_GOAL, StepTrackingService.DEFAULT_GOAL)) }
            var range by remember { mutableStateOf("Week") }
            var sensorAvailable by remember { mutableStateOf(hasStepSensor()) }
            val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
                val activityGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    result[Manifest.permission.ACTIVITY_RECOGNITION] == true ||
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
                if (activityGranted) startTracking() else sensorAvailable = false
            }

            LaunchedEffect(Unit) {
                val missing = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.ACTIVITY_RECOGNITION)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray()) else startTracking()
            }
            LaunchedEffect(Unit) {
                while (true) { steps = todaySteps(); delay(1500) }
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
                                TextButton(onClick = { dark = !dark }) { Text(if (dark) "Light" else "Dark", fontSize = 12.sp) }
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
                        val values = if (range == "Week") lastDays(7) else lastDays(30)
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
                            Column(Modifier.padding(18.dp)) {
                                Text("Daily step goal", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text("Make your target work for you", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f))
                                Spacer(Modifier.height(10.dp))
                                Text(goal.pretty(), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Slider(value = goal.toFloat(), onValueChange = { goal = (it / 500f).roundToInt() * 500 }, valueRange = 2000f..20000f, steps = 35, onValueChangeFinished = { prefs.edit().putInt(StepTrackingService.KEY_GOAL, goal).apply() })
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

private fun Long.pretty(): String = String.format(Locale.US, "%,d", this)
private fun Int.pretty(): String = String.format(Locale.US, "%,d", this)
private fun Double.format1(): String = String.format(Locale.US, "%.1f", this)
