package com.lifestyletracker.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lifestyletracker.ui.AppTheme
import com.lifestyletracker.ui.Question

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme(null) {
                Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(12.dp)) {
                    Question("What happens with your health data")
                    Text("This app reads your steps, sleep, heart rate and, where available, blood oxygen, breathing rate, skin temperature and heart rate variability to show them to you, to save daily totals, and to send one evening step reminder.")
                    Text("It never changes your health data. The totals are kept in an encrypted database on this phone. The app has no internet permission, so it can't send them anywhere. They leave the phone only if you export a backup yourself.")
                    Text("You can stop this at any time in Health Connect, or delete everything in the app's settings.")
                }
            }
        }
    }
}
