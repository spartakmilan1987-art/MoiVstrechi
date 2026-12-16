package ru.moi.vstrechi

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

private val Blue = Color(0xFF245C9A)
data class Meeting(val id: Long, val client: String, val phone: String, val cemetery: String, val date: String, val time: String, val task: String, val remind: Int)

class MainActivity : ComponentActivity() {
    private var previewRingtone: android.media.Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createMeetingChannel()

        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 22)
        }
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Blue)) { CalendarScreen(this) } }
    }

    override fun onResume() {
        super.onResume()
        MeetingWidgetProvider.updateAll(this)
        if (android.os.Build.VERSION.SDK_INT >= 31 && getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
            load(this).forEach { schedule(this, it) }
        }
    }

    fun requestFullScreenPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
    }

    fun setAlarmVibration(enabled: Boolean) {
        getSharedPreferences("meetings", MODE_PRIVATE).edit().putBoolean("alarm_vibration", enabled).apply()
        createMeetingChannel()
    }

    fun requestExactAlarmPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
    }

    private fun createMeetingChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel("meetings_alarm_v2") == null) {
            val channel = NotificationChannel("meetings_alarm_v2", "Будильник встреч", NotificationManager.IMPORTANCE_HIGH)
            channel.setSound(null, null)
            channel.enableVibration(false)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 41 && resultCode == RESULT_OK) {
            val uri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            getSharedPreferences("meetings", MODE_PRIVATE).edit().putString("alarm_sound", uri?.toString()).apply()
            createMeetingChannel()
        } else if (requestCode == 42 && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                getSharedPreferences("meetings", MODE_PRIVATE).edit().putString("alarm_sound", uri.toString()).apply()
            }
        }
    }

    fun previewAlarmSound() {
        try {
            previewRingtone?.stop()
            val saved = getSharedPreferences("meetings", MODE_PRIVATE).getString("alarm_sound", null)
            val uri = saved?.let { Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            previewRingtone = uri?.let { RingtoneManager.getRingtone(this, it) }
            previewRingtone?.play()
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        try { previewRingtone?.stop() } catch (_: Exception) { }
        previewRingtone = null
        super.onDestroy()
    }

    fun chooseCustomAlarmSound() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 42)
    }

    fun chooseAlarmSound() {
        val current = getSharedPreferences("meetings", MODE_PRIVATE).getString("alarm_sound", null)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Выбери звук напоминания")
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current?.let { Uri.parse(it) })
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        }
        startActivityForResult(intent, 41)
    }
}

@Composable
private fun CalendarScreen(ctx: Context) {
    val entries = remember { mutableStateListOf<Meeting>().apply { addAll(load(ctx)) } }
    val now = remember { Calendar.getInstance() }
    var month by remember { mutableIntStateOf(now.get(Calendar.MONTH)) }
    var year by remember { mutableIntStateOf(now.get(Calendar.YEAR)) }
    var selected by remember { mutableStateOf(key(year, month, now.get(Calendar.DAY_OF_MONTH))) }
    var query by remember { mutableStateOf("") }
    var alarmVolume by remember { mutableFloatStateOf(ctx.getSharedPreferences("meetings", Context.MODE_PRIVATE).getFloat("alarm_volume", 1f)) }
    var alarmVibration by remember { mutableStateOf(ctx.getSharedPreferences("meetings", Context.MODE_PRIVATE).getBoolean("alarm_vibration", true)) }
    var editing by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    val monthTitle = remember(month, year) {
        Calendar.getInstance().apply { set(year, month, 1) }.let {
            SimpleDateFormat("LLLL yyyy", Locale("ru")).format(it.time).replaceFirstChar { c -> c.uppercase() }
        }
    }
    Scaffold(
        floatingActionButton = { FloatingActionButton(onClick = { editing = true }) { Icon(Icons.Default.Add, "Добавить встречу") } }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Мои встречи", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { optionsOpen = true }) { Text("Опции ⚙") }
            }
            Spacer(Modifier.height(12.dp))
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(monthTitle, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Row {
                            TextButton(onClick = { if (month == 0) { month = 11; year-- } else month-- }) { Text("‹", fontSize = 24.sp) }
                            TextButton(onClick = { if (month == 11) { month = 0; year++ } else month++ }) { Text("›", fontSize = 24.sp) }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").forEach {
                            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, color = Color.Gray)
                        }
                    }
                    val cal = Calendar.getInstance().apply { set(year, month, 1) }
                    val offset = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                    val count = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    val rows = (offset + count + 6) / 7
                    repeat(rows) { r ->
                        Row(Modifier.fillMaxWidth()) {
                            repeat(7) { c ->
                                val day = r * 7 + c - offset + 1
                                Box(Modifier.weight(1f).height(44.dp).padding(2.dp).then(
                                    if (day in 1..count) Modifier.clickable { selected = key(year, month, day); query = "" } else Modifier
                                ), contentAlignment = Alignment.Center) {
                                    if (day in 1..count) {
                                        val dateKey = key(year, month, day)
                                        val active = entries.any { it.date == dateKey }
                                        Column(Modifier.fillMaxSize().background(if (selected == dateKey) Color(0xFFE5EFFA) else Color.Transparent, RoundedCornerShape(10.dp)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                            Text("$day", color = if (selected == dateKey) Blue else Color.DarkGray, fontWeight = if (selected == dateKey) FontWeight.Bold else FontWeight.Normal)
                                            if (active) Box(Modifier.size(5.dp).background(Blue, CircleShape))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Поиск по клиенту или кладбищу") }, leadingIcon = { Icon(Icons.Default.Search, null) })
            Spacer(Modifier.height(8.dp))
            Text(if (query.isBlank()) "Встречи · ${selected.substring(8,10)}.${selected.substring(5,7)}.${selected.substring(0,4)}" else "Результаты поиска", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            val shown = if (query.isBlank()) entries.filter { it.date == selected }.sortedBy { it.time } else entries.filter { it.client.contains(query, true) || it.cemetery.contains(query, true) }.sortedWith(compareBy<Meeting> { it.date }.thenBy { it.time })
            if (shown.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Text("Встреч пока нет", color = Color.Gray) }
            else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
                items(shown, key = { it.id }) { m ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            val meetingMoment = try {
                                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("${m.date} ${m.time}")?.time ?: 0L
                            } catch (_: Exception) { 0L }
                            val isPast = meetingMoment in 1 until System.currentTimeMillis()
                            val titleColor = if (isPast) Color.Gray else Color(0xFF176B45)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${m.client} · ${m.time}", Modifier.weight(1f), fontWeight = FontWeight.Bold,
                                    color = titleColor, textDecoration = if (isPast) TextDecoration.LineThrough else TextDecoration.None)
                                Surface(color = if (isPast) Color(0xFFECEFF1) else Color(0xFFE4F4EA), shape = RoundedCornerShape(20.dp)) {
                                    Text(if (isPast) "Завершена" else "Предстоит", Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                        color = titleColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (m.phone.isNotBlank()) Text(m.phone, color = if (isPast) Color.Gray else Color.Unspecified)
                            if (m.cemetery.isNotBlank()) Text("Кладбище: ${m.cemetery}", color = if (isPast) Color.Gray else Color.Unspecified)
                            if (m.task.isNotBlank()) Text("Что сделать: ${m.task}", color = if (isPast) Color.Gray else Color.Unspecified)
                            TextButton(onClick = { entries.remove(m); save(ctx, entries); cancel(ctx, m.id) }) { Text("Удалить", color = Color.Red) }
                        }
                    }
                }
            }
        }
    }
    if (optionsOpen) {
        AlertDialog(
            onDismissRequest = { optionsOpen = false },
            title = { Text("Опции") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Звук и напоминания", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { (ctx as? MainActivity)?.chooseAlarmSound() }, Modifier.fillMaxWidth()) { Text("Выбрать системный звук") }
                    OutlinedButton(onClick = { (ctx as? MainActivity)?.chooseCustomAlarmSound() }, Modifier.fillMaxWidth()) { Text("Выбрать свой аудиофайл") }
                    OutlinedButton(onClick = { (ctx as? MainActivity)?.previewAlarmSound() }, Modifier.fillMaxWidth()) { Text("Проверить звук") }
                    Text("Громкость сигнала: ${(alarmVolume * 100).toInt()}%")
                    Slider(value = alarmVolume, onValueChange = { alarmVolume = it; ctx.getSharedPreferences("meetings", Context.MODE_PRIVATE).edit().putFloat("alarm_volume", it).apply() }, valueRange = 0f..1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = alarmVibration, onCheckedChange = { alarmVibration = it; (ctx as? MainActivity)?.setAlarmVibration(it) })
                        Text("Вибрация при напоминании")
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 34 && !ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
                        TextButton(onClick = { (ctx as? MainActivity)?.requestFullScreenPermission() }) { Text("Разрешить полноэкранный будильник") }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 31 && !ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                        TextButton(onClick = { (ctx as? MainActivity)?.requestExactAlarmPermission() }) { Text("Разрешить точные напоминания") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { optionsOpen = false }) { Text("Готово") } }
        )
    }
    if (editing) MeetingEditor(selected, { editing = false }) { m ->
        entries.removeAll { it.id == m.id }
        entries.add(m); save(ctx, entries); schedule(ctx, m); editing = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeetingEditor(defaultDate: String, close: () -> Unit, saveMeeting: (Meeting) -> Unit) {
    var client by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var cemetery by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(defaultDate) }
    var time by remember { mutableStateOf("10:00") }
    var task by remember { mutableStateOf("") }
    var reminder by remember { mutableIntStateOf(1) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val parsedDate = remember(date) {
        try {
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false; timeZone = TimeZone.getTimeZone("UTC") }
            f.parse(date)
        } catch (_: Exception) { null }
    }
    val initialDateMillis = parsedDate?.time ?: System.currentTimeMillis()
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
    val timeParts = time.split(":")
    val initialHour = timeParts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 10
    val initialMinute = timeParts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    val timeState = rememberTimePickerState(initialHour = initialHour, initialMinute = initialMinute, is24Hour = true)

    AlertDialog(onDismissRequest = close, title = { Text("Новая встреча") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(client, { client = it }, label = { Text("Имя клиента *") })
            OutlinedTextField(phone, { phone = it }, label = { Text("Телефон") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(cemetery, { cemetery = it }, label = { Text("Кладбище") })
            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Дата: " + (parsedDate?.let { SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(it) } ?: date))
            }
            OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Время: $time")
            }
            OutlinedTextField(task, { task = it }, label = { Text("Что нужно сделать / померить") }, minLines = 2)
            Text("Напомнить заранее")
            listOf(1, 0).forEach { n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(reminder == n, { reminder = n })
                    Text(if (n == 1) "За 1 минуту" else "В момент встречи")
                }
            }
        }
    }, confirmButton = { TextButton(onClick = {
        if (client.isNotBlank() && validDate(date) && validTime(time)) saveMeeting(Meeting(System.currentTimeMillis(), client.trim(), phone.trim(), cemetery.trim(), date, time, task.trim(), reminder))
    }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { millis ->
                        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply { timeInMillis = millis }
                        date = String.format(Locale.US, "%04d-%02d-%02d", calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH))
                    }
                    showDatePicker = false
                }) { Text("Выбрать") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Отмена") } }
        ) {
            DatePicker(state = dateState, title = { Text("Выбери дату") }, headline = { Text("День, месяц и год") })
        }
    }

    if (showTimePicker) {
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Выбери время") },
            text = { TimePicker(state = timeState, layoutType = TimePickerLayoutType.Vertical) },
            confirmButton = {
                TextButton(onClick = {
                    time = String.format(Locale.US, "%02d:%02d", timeState.hour, timeState.minute)
                    showTimePicker = false
                }) { Text("Выбрать") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("Отмена") } }
        )
    }
}

private fun key(y: Int, m: Int, d: Int) = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
private fun validDate(s: String) = try { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); f.isLenient = false; f.parse(s) != null } catch (_: Exception) { false }
private fun validTime(s: String) = Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$").matches(s)
private fun save(ctx: Context, list: List<Meeting>) {
    val a = JSONArray()
    list.forEach { m -> a.put(JSONObject().apply {
        put("id",m.id); put("client",m.client); put("phone",m.phone); put("cemetery",m.cemetery)
        put("date",m.date); put("time",m.time); put("task",m.task); put("remind",m.remind)
    }) }
    ctx.getSharedPreferences("meetings", Context.MODE_PRIVATE).edit().putString("items", a.toString()).apply()
    MeetingWidgetProvider.updateAll(ctx)
}
private fun load(ctx: Context): List<Meeting> = try {
    val a = JSONArray(ctx.getSharedPreferences("meetings", Context.MODE_PRIVATE).getString("items", "[]"))
    (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Meeting(o.getLong("id"),o.getString("client"),o.optString("phone"),o.optString("cemetery"),o.getString("date"),o.getString("time"),o.optString("task"),o.optInt("remind",60)) } }
} catch (_: Exception) { emptyList() }

private fun schedule(ctx: Context, m: Meeting) {
    try {
        val triggerAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("${m.date} ${m.time}")!!.time - m.remind * 60000L
        if (triggerAt <= System.currentTimeMillis()) return
        val intent = Intent(ctx, ReminderReceiver::class.java).apply {
            putExtra("meetingId", m.id)
            putExtra("client", m.client)
            putExtra("cemetery", m.cemetery)
            putExtra("time", m.time)
            putExtra("task", m.task)
        }
        val pending = PendingIntent.getBroadcast(ctx, m.id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarm = ctx.getSystemService(AlarmManager::class.java)
        try {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    } catch (_: Exception) { }
}
private fun cancel(ctx: Context, id: Long) {
    val p = PendingIntent.getBroadcast(ctx, id.toInt(), Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
    if (p != null) ctx.getSystemService(AlarmManager::class.java).cancel(p)
}
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            load(context).forEach { schedule(context, it) }
            return
        }
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            putExtras(intent)
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(serviceIntent)
        else context.startService(serviceIntent)
    }
}
