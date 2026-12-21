package org.accesspath.prototype

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var event by mutableStateOf(FakeEvent.initial)
            MaterialTheme {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Text("AccessPath debug harness", style = MaterialTheme.typography.h5)
                    Text("M00: menu and fake event. This prototype does not guide travel.")
                    Button(onClick = { event = FakeEvent.sample }) { Text("Show sample event") }
                    Text(event, style = MaterialTheme.typography.body1)
                    Button(onClick = { event = FakeEvent.initial }) { Text("Reset sample event") }
                    if (BuildConfig.DEBUG) {
                        Button(onClick = {
                            startActivity(Intent().setClassName(this@MainActivity, "org.accesspath.prototype.VisionHarnessActivity"))
                        }) { Text("Explore or find objects (M01 prototype)") }
                    }
                }
            }
        }
    }
}
