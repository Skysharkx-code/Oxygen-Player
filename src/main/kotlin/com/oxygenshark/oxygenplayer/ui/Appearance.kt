package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.AppSettings

/**
 * Внешний вид: плотность стекла, затемнение и размытие обоев, скругление углов, шрифт и размер текста.
 * Значения хранятся в настройках; слайдеры сохраняют их, когда пользователь отпускает ползунок.
 */
object Appearance {
    /** Множитель непрозрачности стеклянных карточек. 1 — как раньше, больше — плотнее. */
    var glass by mutableStateOf(AppSettings.getFloat("a_glass", 1f))
        private set

    /** Стиль стекла: "liquid" — окрашено оттенком, как краска; "clear" — почти прозрачное, видны обои. */
    var glassStyle by mutableStateOf(AppSettings.getString("a_gstyle", "liquid"))
        private set

    /** Затемнение обоев от 0 до 1. */
    var dim by mutableStateOf(AppSettings.getFloat("a_dim", 0.35f))
        private set

    /** Размытие обоев в пикселях уменьшенной копии. 0 — без размытия. */
    var blur by mutableStateOf(AppSettings.getFloat("a_blur", 0f).toInt())
        private set

    /** Множитель скругления углов карточек и окон. */
    var radius by mutableStateOf(AppSettings.getFloat("a_radius", 1f))
        private set

    /** "sans", "serif" или "mono". */
    var font by mutableStateOf(AppSettings.getString("a_font", "sans"))
        private set

    /** Множитель размера текста интерфейса. */
    var fontScale by mutableStateOf(AppSettings.getFloat("a_fscale", 1f))
        private set

    fun update(
        glass: Float? = null,
        dim: Float? = null,
        blur: Int? = null,
        radius: Float? = null,
        font: String? = null,
        fontScale: Float? = null,
        glassStyle: String? = null
    ) {
        glass?.let { this.glass = it }
        dim?.let { this.dim = it }
        blur?.let { this.blur = it }
        radius?.let { this.radius = it }
        font?.let { this.font = it }
        fontScale?.let { this.fontScale = it }
        glassStyle?.let { this.glassStyle = it }
    }

    fun save() {
        AppSettings.setFloat("a_glass", glass)
        AppSettings.setFloat("a_dim", dim)
        AppSettings.setFloat("a_blur", blur.toFloat())
        AppSettings.setFloat("a_radius", radius)
        AppSettings.setString("a_font", font)
        AppSettings.setFloat("a_fscale", fontScale)
        AppSettings.setString("a_gstyle", glassStyle)
    }
}

/** Шрифт из resources/fonts: Regular и Bold, с кириллицей. Лицензии SIL OFL лежат рядом (OFL-*.txt). */
private fun bundledFamily(regular: String, bold: String): FontFamily = FontFamily(
    Font(resource = "fonts/$regular", weight = FontWeight.Normal),
    Font(resource = "fonts/$bold", weight = FontWeight.Bold)
)

/** Дополнительные шрифты по id из Appearance.font. */
private val bundledFonts: Map<String, FontFamily> by lazy {
    mapOf(
        "modern" to bundledFamily("Montserrat-Regular.ttf", "Montserrat-Bold.ttf"),
        "clean" to bundledFamily("SourceSans3-Regular.ttf", "SourceSans3-Bold.ttf"),
        "slab" to bundledFamily("Bitter-Regular.ttf", "Bitter-Bold.ttf"),
        "humanist" to bundledFamily("FiraSans-Regular.ttf", "FiraSans-Bold.ttf"),
        "inter" to FontFamily(
            Font(resource = "fonts/Inter-Regular.otf", weight = FontWeight.Normal),
            Font(resource = "fonts/Inter-Medium.otf", weight = FontWeight.Medium),
            Font(resource = "fonts/Inter-SemiBold.otf", weight = FontWeight.SemiBold),
            Font(resource = "fonts/Inter-Bold.otf", weight = FontWeight.Bold)
        ),
        "editorial" to FontFamily(
            Font(resource = "fonts/CrimsonText-Regular.ttf", weight = FontWeight.Normal),
            Font(resource = "fonts/CrimsonText-SemiBold.ttf", weight = FontWeight.SemiBold),
            Font(resource = "fonts/CrimsonText-Bold.ttf", weight = FontWeight.Bold)
        ),
        "lora" to FontFamily(
            Font(resource = "fonts/Lora.ttf", weight = FontWeight.Normal),
            Font(resource = "fonts/Lora.ttf", weight = FontWeight.Bold)
        )
    )
}

/**
 * Типографика интерфейса с выбранным шрифтом и размером.
 * titleLarge намеренно не меняется: им рисуется текст песни, он остаётся как был.
 */
fun appTypography(): Typography {
    val base = Typography()
    val family: FontFamily? = when (Appearance.font) {
        "serif" -> FontFamily.Serif
        "mono" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> bundledFonts[Appearance.font]
    }
    val k = Appearance.fontScale

    fun TextStyle.adj(): TextStyle = copy(
        fontFamily = family ?: fontFamily,
        fontSize = if (fontSize.isSp) fontSize * k else fontSize,
        lineHeight = if (lineHeight.isSp) lineHeight * k else lineHeight
    )

    return base.copy(
        displayLarge = base.displayLarge.adj(),
        displayMedium = base.displayMedium.adj(),
        displaySmall = base.displaySmall.adj(),
        headlineLarge = base.headlineLarge.adj(),
        headlineMedium = base.headlineMedium.adj(),
        headlineSmall = base.headlineSmall.adj(),
        titleMedium = base.titleMedium.adj(),
        titleSmall = base.titleSmall.adj(),
        bodyLarge = base.bodyLarge.adj(),
        bodyMedium = base.bodyMedium.adj(),
        bodySmall = base.bodySmall.adj(),
        labelLarge = base.labelLarge.adj(),
        labelMedium = base.labelMedium.adj(),
        labelSmall = base.labelSmall.adj()
    )
}

/** Тема целиком: оттенок и все настройки внешнего вида. Обои в тему не входят: это личная картинка. */
data class ThemePreset(
    val name: String,
    val tint: String,
    val glass: Float,
    val dim: Float,
    val blur: Int,
    val radius: Float,
    val font: String,
    val fontScale: Float
) {
    fun encode(): String =
        listOf(name.replace('|', ' ').replace('\n', ' '), tint, glass, dim, blur, radius, font, fontScale).joinToString("|")

    companion object {
        fun decode(line: String): ThemePreset? {
            val p = line.split('|')
            if (p.size != 8) return null
            return ThemePreset(
                name = p[0],
                tint = p[1],
                glass = p[2].toFloatOrNull() ?: return null,
                dim = p[3].toFloatOrNull() ?: return null,
                blur = p[4].toIntOrNull() ?: return null,
                radius = p[5].toFloatOrNull() ?: return null,
                font = p[6],
                fontScale = p[7].toFloatOrNull() ?: return null
            )
        }
    }
}

/** Встроенные темы. Названия по-русски, при показе переводятся через tr(). */
private val builtInThemes = listOf(
    ThemePreset("Классика", "mint", 1f, 0.35f, 0, 1f, "sans", 1f),
    ThemePreset("Матовое стекло", "graphite", 1.5f, 0.5f, 10, 1f, "sans", 1f),
    ThemePreset("Прозрачное", "sky", 0.55f, 0.25f, 0, 1.2f, "sans", 1f),
    ThemePreset("Острые углы", "violet", 1f, 0.4f, 0, 0.35f, "mono", 0.95f),
    ThemePreset("Мягкий", "sakura", 1.1f, 0.45f, 6, 1.5f, "serif", 1.05f)
)

private fun loadThemes(): List<ThemePreset> =
    AppSettings.getString("a_themes", "").lines().mapNotNull { ThemePreset.decode(it) }

private fun saveThemes(list: List<ThemePreset>) =
    AppSettings.setString("a_themes", list.joinToString("\n") { it.encode() })

/** Раздел настроек «Внешний вид»: готовые и свои темы, стекло, обои, форма, шрифты. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceSection(tintId: String, onTint: (String) -> Unit) {
    var saved by remember { mutableStateOf(loadThemes()) }
    var nameInput by remember { mutableStateOf("") }

    fun apply(p: ThemePreset) {
        onTint(p.tint)
        Appearance.update(p.glass, p.dim, p.blur, p.radius, p.font, p.fontScale)
        Appearance.save()
    }

    Text(tr("Готовые темы"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        builtInThemes.forEach { p ->
            OutlinedButton(onClick = { apply(p) }) { Text(tr(p.name)) }
        }
        saved.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { apply(p) }) { Text(p.name) }
                TextButton(onClick = {
                    saved = saved - p
                    saveThemes(saved)
                }) { Text("✕") }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = nameInput,
            onValueChange = { nameInput = it },
            singleLine = true,
            label = { Text(tr("Название темы")) }
        )
        Button(
            enabled = nameInput.isNotBlank(),
            onClick = {
                val p = ThemePreset(
                    nameInput.trim().replace('|', ' '),
                    tintId, Appearance.glass, Appearance.dim, Appearance.blur,
                    Appearance.radius, Appearance.font, Appearance.fontScale
                )
                saved = saved.filterNot { it.name == p.name } + p
                saveThemes(saved)
                nameInput = ""
            }
        ) { Text(tr("Сохранить текущую тему")) }
    }

    Spacer(Modifier.height(4.dp))
    var glassShapeOpen by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { glassShapeOpen = !glassShapeOpen }) {
        Text(
            if (glassShapeOpen) "${tr("Стекло, обои и форма")} ▲"
            else "${tr("Стекло, обои и форма")} ▼"
        )
    }
    AnimatedVisibility(
        visible = glassShapeOpen,
        enter = fadeIn(tween(200)) + expandVertically(tween(220)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(180))
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Стекло и обои"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(tr("Тип стекла"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("liquid" to tr("Жидкое стекло"), "clear" to tr("Прозрачное стекло")).forEach { (id, label) ->
                    val choose = {
                        Appearance.update(glassStyle = id)
                        Appearance.save()
                    }
                    if (Appearance.glassStyle == id) Button(onClick = choose) { Text(label) }
                    else OutlinedButton(onClick = choose) { Text(label) }
                }
            }
            SettingSlider(tr("Плотность стекла"), Appearance.glass, 0.3f..1.8f, live = true, text = { "${(it * 100).toInt()}%" }) {
                Appearance.update(glass = it)
            }
            SettingSlider(tr("Затемнение обоев"), Appearance.dim, 0f..0.85f, live = true, text = { "${(it * 100).toInt()}%" }) {
                Appearance.update(dim = it)
            }
            SettingSlider(tr("Размытие обоев"), Appearance.blur.toFloat(), 0f..24f, live = false, text = { "${it.toInt()}" }) {
                Appearance.update(blur = it.toInt())
            }

            Spacer(Modifier.height(4.dp))
            Text(tr("Форма"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            SettingSlider(tr("Скругление углов"), Appearance.radius, 0.2f..1.6f, live = true, text = { "${(it * 100).toInt()}%" }) {
                Appearance.update(radius = it)
            }
        }
    }

    Spacer(Modifier.height(4.dp))
    Text(tr("Шрифты и текст"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "sans" to tr("Обычный"),
            "serif" to tr("С засечками"),
            "mono" to tr("Моноширинный"),
            "modern" to tr("Современный"),
            "clean" to tr("Чистый"),
            "slab" to tr("Слэб"),
            "humanist" to tr("Гуманист"),
            "inter" to "Inter",
            "editorial" to tr("Книжный"),
            "lora" to "Lora",
            "cursive" to tr("Рукописный")
        ).forEach { (id, label) ->
            val choose = {
                Appearance.update(font = id)
                Appearance.save()
            }
            if (Appearance.font == id) Button(onClick = choose) { Text(label) }
            else OutlinedButton(onClick = choose) { Text(label) }
        }
    }
    SettingSlider(tr("Размер текста интерфейса"), Appearance.fontScale, 0.8f..1.4f, live = false, text = { "${(it * 100).toInt()}%" }) {
        Appearance.update(fontScale = it)
    }
    Text(tr("Шрифт и размер не меняют текст песни."), color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.labelSmall)
}

/**
 * Ползунок с подписью. При live = false значение применяется, только когда ползунок отпущен
 * (для размытия обоев и размера текста: пересчёт на каждом шаге был бы слишком тяжёлым).
 */
@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    live: Boolean,
    text: (Float) -> String,
    onChange: (Float) -> Unit
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.weight(1f))
            Text(text(drag ?: value), color = Color.White.copy(alpha = 0.6f))
        }
        Slider(
            value = drag ?: value,
            onValueChange = {
                drag = it
                if (live) onChange(it)
            },
            onValueChangeFinished = {
                drag?.let(onChange)
                drag = null
                Appearance.save()
            },
            valueRange = range
        )
    }
}
