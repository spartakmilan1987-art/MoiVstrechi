package ru.moi.vstrechi

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION") window.addFlags( android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON )
        }
        val client = intent.getStringExtra("client") ?: "Встреча"
        val time = intent.getStringExtra("time") ?: ""
        val cemetery = intent.getStringExtra("cemetery") ?: ""
        val task = intent.getStringExtra("task") ?: ""
        setContent { MaterialTheme { AlarmScreen(client, time, cemetery, task, ::stopAlarm, ::snooze) } }
    }

    private fun stopAlarm() {
        startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_STOP))
        finish()
    }
    private fun snooze() {
        val service = Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE).apply { putExtras(intent) }
        startService(service)
        finish()
    }
}

@Composable
private fun AlarmScreen(client: String, time: String, cemetery: String, task: String, stop: () -> Unit, snooze: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("ПОРА НА ВСТРЕЧУ", fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(20.dp))
        Text(client, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (time.isNotBlank()) Text(time, fontSize = 24.sp)
        if (cemetery.isNotBlank()) Text("Кладбище: $cemetery", modifier = Modifier.padding(top = 12.dp))
        if (task.isNotBlank()) Text("Что сделать: $task", modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(36.dp))
        Button(onClick = snooze, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Отложить на 5 минут") }
        Spacer(Modifier.height(12.dp))
        Button(onClick = stop, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Отключить будильник") }
    }
}
