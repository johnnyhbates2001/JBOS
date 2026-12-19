package dev.jbos.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.theme.JbosTheme

/** The single Activity. Every screen is a Compose destination inside [JbosNavHost]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as JbosApp).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    JbosNavHost(container)
                }
            }
        }
    }
}
