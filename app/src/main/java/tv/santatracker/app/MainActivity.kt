package tv.santatracker.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import tv.santatracker.core.Land
import tv.santatracker.core.Route
import tv.santatracker.core.Tracker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The tracker is meant to run all evening as a living-room display.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val route = Route.parse(assets.open("route.tsv").bufferedReader().use { it.readText() })
        val land = Land.parse(assets.open("land.txt").bufferedReader().use { it.readText() })

        setContent { SantaApp(Tracker(route), land) }
    }
}
