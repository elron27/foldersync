package de.fotoabgleich.mess.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h1100dp-xhdpi")
class OberflaecheTest {
    private fun alle(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { alle(v.getChildAt(it)) } else emptyList()

    @Test fun `startet, verlangt Erlaubnisse vor jeder Messung und verdeckt das Passwort`() {
        val a = Robolectric.buildActivity(HauptActivity::class.java).setup().get()
        val views = alle(a.window.decorView)
        val knoepfe = views.filterIsInstance<Button>()
        assertEquals(7, knoepfe.size)
        knoepfe.single { "Messen" in it.text }.performClick()
        assertTrue(views.filterIsInstance<TextView>().any { "Es fehlen Erlaubnisse" in it.text })
        val passwort = views.filterIsInstance<EditText>().last().apply { setText("geheim") }
        assertTrue(passwort.transformationMethod is PasswordTransformationMethod)

        val w = a.window.decorView
        val bild = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
        w.draw(Canvas(bild))
        File("build/oberflaeche.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
