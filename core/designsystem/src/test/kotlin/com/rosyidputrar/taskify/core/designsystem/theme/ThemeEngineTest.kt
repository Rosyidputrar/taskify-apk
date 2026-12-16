package com.rosyidputrar.taskify.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.materialkolor.dynamiccolor.ColorSpec
import com.rosyidputrar.taskify.core.designsystem.component.MoodDark
import com.rosyidputrar.taskify.core.designsystem.component.MoodLight
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Tema apa pun — siap pakai maupun kustom dari warna dasar sembarang — harus tetap terbaca:
 * pasangan teks/latar utama & warna modul ≥ 4.5:1 (WCAG AA teks normal).
 */
class ThemeEngineTest {
    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return (maxOf(la, lb) / minOf(la, lb)).toDouble()
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, min: Double = 4.5) {
        val r = ratio(fg, bg)
        assertTrue(r >= min, "$label = %.2f (butuh ≥ %.1f)".format(r, min))
    }

    private fun check(label: String, spec: ThemeSpec, dark: Boolean) {
        val s: ColorScheme = ThemeEngine.scheme(spec, dark)
        val pairs = listOf(
            "onSurface/surface" to (s.onSurface to s.surface),
            "onBackground/background" to (s.onBackground to s.background),
            "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
            "onSurfaceMuted/surface" to (s.onSurfaceMuted to s.surface),
            "onSurfaceMuted/containerLow" to (s.onSurfaceMuted to s.surfaceContainerLow),
            "onSurfaceMuted/containerHigh" to (s.onSurfaceMuted to s.surfaceContainerHigh),
            "onSurface/containerHighest" to (s.onSurface to s.surfaceContainerHighest),
            "onPrimary/primary" to (s.onPrimary to s.primary),
            "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
            "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
            "onTertiary/tertiary" to (s.onTertiary to s.tertiary),
            "onError/error" to (s.onError to s.error),
            "primary/surface" to (s.primary to s.surface),
        )
        for ((name, pair) in pairs) {
            val r = ratio(pair.first, pair.second)
            assertTrue(r >= 4.5, "$label ${if (dark) "gelap" else "terang"}: $name = %.2f".format(r))
        }
        val modules = ModuleColors(dark, spec, s.primary)
        for (m in TaskifyModule.entries) {
            val accent = modules.accent(m)
            assertTrue(ratio(accent, s.background) >= 4.5, "$label ${m.name} vs background = %.2f".format(ratio(accent, s.background)))
            assertTrue(ratio(accent, s.surface) >= 4.5, "$label ${m.name} vs surface = %.2f".format(ratio(accent, s.surface)))
            assertTrue(ratio(modules.onAccent(m), accent) >= 4.5, "$label ${m.name} onAccent = %.2f".format(ratio(modules.onAccent(m), accent)))
        }
    }

    @Test fun everyPresetIsReadableAtEveryContrast() {
        for (p in ThemePalette.entries) for (c in ThemeContrast.entries) for (dark in listOf(false, true)) {
            // KertasTinta/Standar TIDAK lagi dilewati: desain asli harus ikut lolos di jalur
            // umum, dan kesamaan persisnya dengan skema racikan manual diuji terpisah di
            // kertasTintaStandardIsExplicitlyHandcrafted.
            check("${p.name}/${c.name}", ThemeSpec(palette = p, contrast = c), dark)
        }
    }

    /** KertasTinta/Standar = desain asli, diuji eksplisit (bukan dilewati diam-diam). */
    @Test fun kertasTintaStandardIsExplicitlyHandcrafted() {
        for (dark in listOf(false, true)) {
            val spec = ThemeSpec(palette = ThemePalette.KertasTinta, contrast = ThemeContrast.Standard)
            assertTrue(spec.isHandcrafted, "KertasTinta/Standar = desain asli")
            assertEquals(if (dark) DarkScheme else LightScheme, ThemeEngine.scheme(spec, dark))
            val modules = ModuleColors(dark, spec, (if (dark) DarkScheme else LightScheme).primary)
            assertEquals(if (dark) TaskifyModule.Tasks.dark else TaskifyModule.Tasks.light, modules.accent(TaskifyModule.Tasks))
        }
    }

    /**
     * Kontras eksplisit untuk kedua skema racikan manual (bukan hanya lewat jalur preset):
     * semua peran teks diuji di seluruh permukaan, termasuk token teks redup [onSurfaceMuted]
     * yang menggantikan alpha 0.5/0.6 (dulu ~2.2–3.9:1) pada teks informatif.
     */
    @Test fun lightAndDarkSchemesMeetExplicitContrastOnEverySurface() {
        for (dark in listOf(false, true)) {
            val s = if (dark) DarkScheme else LightScheme
            val mode = if (dark) "gelap" else "terang"
            val surfaces = listOf(
                "surface" to s.surface,
                "background" to s.background,
                "surfaceContainerLowest" to s.surfaceContainerLowest,
                "surfaceContainerLow" to s.surfaceContainerLow,
                "surfaceContainer" to s.surfaceContainer,
                "surfaceContainerHigh" to s.surfaceContainerHigh,
                "surfaceContainerHighest" to s.surfaceContainerHighest,
            )
            for ((surfaceName, bg) in surfaces) {
                assertContrast("$mode onSurface/$surfaceName", s.onSurface, bg)
                assertContrast("$mode onBackground/$surfaceName", s.onBackground, bg)
                assertContrast("$mode onSurfaceVariant/$surfaceName", s.onSurfaceVariant, bg)
                assertContrast("$mode onSurfaceMuted/$surfaceName", s.onSurfaceMuted, bg)
            }
            assertContrast("$mode onPrimary/primary", s.onPrimary, s.primary)
            assertContrast("$mode onPrimaryContainer/primaryContainer", s.onPrimaryContainer, s.primaryContainer)
            assertContrast("$mode onSecondaryContainer/secondaryContainer", s.onSecondaryContainer, s.secondaryContainer)
            assertContrast("$mode onTertiary/tertiary", s.onTertiary, s.tertiary)
            assertContrast("$mode onError/error", s.onError, s.error)
        }
    }

    /**
     * Warna bernama (teks/ikon di kartu, badge kategori, filter tag) ≥ 4.5:1 di terang & gelap.
     * Permukaan yang diuji = tempat warna ini benar-benar dipakai (bukan containerHighest).
     */
    @Test fun namedPaletteMeetsContrastInBothModes() {
        for (dark in listOf(false, true)) {
            val s = if (dark) DarkScheme else LightScheme
            val mode = if (dark) "gelap" else "terang"
            val surfaces = listOf(
                "surface" to s.surface,
                "background" to s.background,
                "surfaceContainerLow" to s.surfaceContainerLow,
                "surfaceContainerHigh" to s.surfaceContainerHigh,
            )
            for (name in NamedPalette.names) {
                val tone = NamedPalette.color(name, dark)
                for ((surfaceName, bg) in surfaces) {
                    assertContrast("NamedPalette/$name $mode vs $surfaceName", tone, bg)
                }
            }
        }
    }

    /**
     * Nada mood 1–5. Dipakai sebagai ikon/batang grafik — sebagai grafis ambang 3:1
     * sebenarnya cukup, tetapi nadanya tampil kecil di samping teks dan audit menemukan
     * mood 2–4 hanya 3.05–3.91:1 di kertas terang. Karena itu target teks normal 4.5:1 dipakai
     * untuk SEMUA nada, di seluruh permukaan kertas/tinta (sekarang ≥ 4.6:1).
     */
    @Test fun moodTonesMeetTextContrast() {
        for (dark in listOf(false, true)) {
            val s = if (dark) DarkScheme else LightScheme
            val tones = if (dark) MoodDark else MoodLight
            val mode = if (dark) "gelap" else "terang"
            assertEquals(5, tones.size, "mood 1–5")
            val surfaces = listOf(
                "surface" to s.surface,
                "background" to s.background,
                "surfaceContainerLow" to s.surfaceContainerLow,
                "surfaceContainer" to s.surfaceContainer,
                "surfaceContainerHigh" to s.surfaceContainerHigh,
                "surfaceContainerHighest" to s.surfaceContainerHighest,
            )
            for ((i, tone) in tones.withIndex()) for ((surfaceName, bg) in surfaces) {
                assertContrast("mood ${i + 1} $mode vs $surfaceName", tone, bg)
            }
        }
    }

    /**
     * Tint modul memakai satu resep [ModuleColors.softContainer] (10% terang / 16% gelap).
     * Teks utama di atasnya tetap ≥ 4.5:1 untuk semua preset, dan [ModuleColors.tint] memang
     * memakai resep yang sama (bukan alpha ad-hoc kedua).
     */
    @Test fun moduleSoftContainerKeepsOnSurfaceReadable() {
        for (spec in ThemePalette.entries.map { ThemeSpec(palette = it) }) for (dark in listOf(false, true)) {
            val s = ThemeEngine.scheme(spec, dark)
            val modules = ModuleColors(dark, spec, s.primary)
            val label = "${spec.palette.name}/${if (dark) "gelap" else "terang"}"
            for (m in TaskifyModule.entries) {
                val accent = modules.accent(m)
                for (surface in listOf(s.surface, s.surfaceContainerLow, s.surfaceContainerHigh)) {
                    assertContrast("$label ${m.name} onSurface/softContainer", s.onSurface, modules.softContainer(accent, surface))
                }
            }
            val notes = modules.accent(TaskifyModule.Notes)
            assertEquals(modules.softContainer(notes, s.surface), modules.tint(TaskifyModule.Notes, s.surface), "$label tint = softContainer")
        }
    }

    /**
     * KertasTinta + Sedang/Tinggi: palet TIDAK di-regenerasi (kontras efektif tetap Standar),
     * tapi teks/garis netral diperkuat (A10) — bukan lagi skema yang sama persis seperti dulu.
     */
    @Test fun kertasTintaContrastBoostsTextWithoutRegeneratingPalette() {
        for (c in listOf(ThemeContrast.Medium, ThemeContrast.High)) for (dark in listOf(false, true)) {
            val spec = ThemeSpec(palette = ThemePalette.KertasTinta, contrast = c)
            assertEquals(ThemeContrast.Standard, spec.effectiveContrast, "kontras KertasTinta terkunci di Standar untuk regenerasi palet")
            assertTrue(spec.isHandcrafted, "KertasTinta/$c tetap desain asli")
            val base = if (dark) DarkScheme else LightScheme
            val s = ThemeEngine.scheme(spec, dark)
            // Selain lima peran teks/garis, skema harus sama persis dengan racikan manual.
            val unboosted = s.copy(
                onBackground = base.onBackground, onSurface = base.onSurface, onSurfaceVariant = base.onSurfaceVariant,
                outline = base.outline, outlineVariant = base.outlineVariant,
            )
            assertSameScheme(base, unboosted, "KertasTinta/$c: hanya teks/garis yang boleh berubah")
            // ...dan kelima peran itu memang diperkuat (rasio naik, bukan sekadar berbeda).
            assertTrue(ratio(s.onSurfaceVariant, s.surface) > ratio(base.onSurfaceVariant, base.surface), "KertasTinta/$c onSurfaceVariant harus lebih kontras")
            assertTrue(ratio(s.outline, s.surface) > ratio(base.outline, base.surface), "KertasTinta/$c outline harus lebih kontras")
            assertTrue(ratio(s.onBackground, s.background) >= ratio(base.onBackground, base.background), "KertasTinta/$c onBackground tidak boleh melemah")
            val modules = ModuleColors(dark, spec, base.primary)
            assertEquals(if (dark) TaskifyModule.Tasks.dark else TaskifyModule.Tasks.light, modules.accent(TaskifyModule.Tasks), "aksen modul KertasTinta/$c tetap racikan manual")
        }
        // Standar = skema asli tanpa perubahan apa pun.
        for (dark in listOf(false, true)) {
            assertEquals(if (dark) DarkScheme else LightScheme, ThemeEngine.scheme(ThemeSpec(palette = ThemePalette.KertasTinta, contrast = ThemeContrast.Standard), dark))
        }
    }

    /**
     * A9 — skema hasil regenerasi HCT: tiap peran harus sama persis dengan DynamicScheme-nya,
     * di terang DAN gelap. Ini pengaman jebakan lama: toColorScheme dulu selalu memakai
     * lightColorScheme, jadi bila satu peran luput dari daftar eksplisit, tema gelap
     * diam-diam mendapat default terang. Palet non-kertas dipakai supaya withPaper tidak
     * menimpa peran permukaan/teks (peran itu diuji lewat withPaper di tes lain).
     */
    @Test fun generatedSchemeRolesMatchDynamicSchemeInBothModes() {
        val specs = listOf(
            ThemeSpec(palette = ThemePalette.Grafit),
            ThemeSpec(ThemePalette.Kustom, 0xFF1D5867.toInt(), ThemeStyle.TonalSpot, paper = false),
        )
        for (spec in specs) for (dark in listOf(false, true)) {
            val ds = ThemeEngine.dynamicScheme(spec.effectiveSeed, spec.effectiveStyle, dark, spec.effectiveContrast.level)
            val s = ThemeEngine.scheme(spec, dark)
            val label = "${spec.palette.name}/dark=$dark"
            val pairs: List<Pair<Color, Int>> = listOf(
                s.primary to ds.primary, s.onPrimary to ds.onPrimary,
                s.primaryContainer to ds.primaryContainer, s.onPrimaryContainer to ds.onPrimaryContainer,
                s.inversePrimary to ds.inversePrimary,
                s.secondary to ds.secondary, s.onSecondary to ds.onSecondary,
                s.secondaryContainer to ds.secondaryContainer, s.onSecondaryContainer to ds.onSecondaryContainer,
                s.tertiary to ds.tertiary, s.onTertiary to ds.onTertiary,
                s.tertiaryContainer to ds.tertiaryContainer, s.onTertiaryContainer to ds.onTertiaryContainer,
                s.background to ds.background, s.onBackground to ds.onBackground,
                s.surface to ds.surface, s.onSurface to ds.onSurface,
                s.surfaceVariant to ds.surfaceVariant, s.onSurfaceVariant to ds.onSurfaceVariant,
                s.surfaceTint to ds.surfaceTint,
                s.inverseSurface to ds.inverseSurface, s.inverseOnSurface to ds.inverseOnSurface,
                s.error to ds.error, s.onError to ds.onError,
                s.errorContainer to ds.errorContainer, s.onErrorContainer to ds.onErrorContainer,
                s.outline to ds.outline, s.outlineVariant to ds.outlineVariant, s.scrim to ds.scrim,
                s.surfaceBright to ds.surfaceBright, s.surfaceContainer to ds.surfaceContainer,
                s.surfaceContainerHigh to ds.surfaceContainerHigh,
                s.surfaceContainerHighest to ds.surfaceContainerHighest,
                s.surfaceContainerLow to ds.surfaceContainerLow,
                s.surfaceContainerLowest to ds.surfaceContainerLowest, s.surfaceDim to ds.surfaceDim,
                s.primaryFixed to ds.primaryFixed, s.primaryFixedDim to ds.primaryFixedDim,
                s.onPrimaryFixed to ds.onPrimaryFixed, s.onPrimaryFixedVariant to ds.onPrimaryFixedVariant,
                s.secondaryFixed to ds.secondaryFixed, s.secondaryFixedDim to ds.secondaryFixedDim,
                s.onSecondaryFixed to ds.onSecondaryFixed, s.onSecondaryFixedVariant to ds.onSecondaryFixedVariant,
                s.tertiaryFixed to ds.tertiaryFixed, s.tertiaryFixedDim to ds.tertiaryFixedDim,
                s.onTertiaryFixed to ds.onTertiaryFixed, s.onTertiaryFixedVariant to ds.onTertiaryFixedVariant,
            )
            for ((actual, expected) in pairs) assertEquals(Color(expected), actual, "$label: peran harus sama dengan DynamicScheme")
        }
    }

    /** Kustom + Sedang/Tinggi: kontras benar-benar diterapkan dan tetap terbaca. */
    @Test fun dynamicSchemeUsesSpec2021ToPreservePalettes() {
        // material-color-utilities 6.x default ke SPEC_2025. Engine sengaja mengunci SPEC_2021
        // agar palet tetap sama dengan 5.0.1 (dibuktikan dengan dump ARGB seluruh peran).
        val ds = ThemeEngine.dynamicScheme(0xFF1D5867.toInt(), ThemeStyle.TonalSpot, dark = false)
        assertEquals(ColorSpec.SpecVersion.SPEC_2021, ds.specVersion, "SPEC_2021 harus dipilih eksplisit")
        assertEquals(0xFF00687C.toInt(), ds.primary, "warna utama harus sama dengan perilaku 5.0.1")
    }

    @Test fun customThemesStayReadableAtHigherContrast() {
        val seeds = ThemeEngine.quickSeeds.map { it.toInt() }
        for (seed in seeds) for (style in ThemeStyle.entries) for (paper in listOf(true, false)) for (c in listOf(ThemeContrast.Medium, ThemeContrast.High)) for (dark in listOf(false, true)) {
            check("seed=%08X/${style.name}/paper=$paper/${c.name}".format(seed), ThemeSpec(ThemePalette.Kustom, seed, style, paper, c), dark)
        }
    }

    /**
     * Dinamis + kontras apa pun: skema dinamis dikembalikan apa adanya, kontras tidak diterapkan.
     * Skema dinamis asli (wallpaper) tidak bisa dibuat di JVM polos, jadi yang diuji di sini
     * adalah perilaku mesin terhadap skema dinamis apa pun — bukan skema wallpaper itu sendiri.
     * Skema wallpaper asli hanya dipakai lewat TaskifyTheme (dynamicLight/DarkColorScheme) dan
     * tidak diuji di Robolectric: di Robolectric WallpaperManager tidak punya warna wallpaper,
     * jadi dynamicLightColorScheme tidak menghasilkan skema wallpaper nyata.
     */
    @Test fun dynamicSchemeIsReturnedUnchangedRegardlessOfContrast() {
        val fakeDynamic = lightColorScheme(
            primary = Color(0xFF123456), onPrimary = Color.White,
            primaryContainer = Color(0xFF234567), onPrimaryContainer = Color.White,
            background = Color(0xFFF0F0F0), onBackground = Color.Black,
            surface = Color.White, onSurface = Color.Black,
        )
        for (c in ThemeContrast.entries) for (dark in listOf(false, true)) {
            assertEquals(fakeDynamic, ThemeEngine.scheme(ThemeSpec(palette = ThemePalette.Dinamis, contrast = c), dark, dynamic = fakeDynamic), "Dinamis/$c harus mengembalikan skema dinamis apa adanya")
        }
    }

    /**
     * ColorScheme tidak punya equals struktural (dua skema dengan peran warna yang sama persis
     * tetap dianggap berbeda bila instansnya berbeda), jadi kesamaan skema dibandingkan
     * peran demi peran.
     */
    private fun assertSameScheme(expected: ColorScheme, actual: ColorScheme, message: String) {
        val roles = listOf(
            ColorScheme::primary to "primary", ColorScheme::onPrimary to "onPrimary",
            ColorScheme::primaryContainer to "primaryContainer", ColorScheme::onPrimaryContainer to "onPrimaryContainer",
            ColorScheme::inversePrimary to "inversePrimary",
            ColorScheme::secondary to "secondary", ColorScheme::onSecondary to "onSecondary",
            ColorScheme::secondaryContainer to "secondaryContainer", ColorScheme::onSecondaryContainer to "onSecondaryContainer",
            ColorScheme::tertiary to "tertiary", ColorScheme::onTertiary to "onTertiary",
            ColorScheme::tertiaryContainer to "tertiaryContainer", ColorScheme::onTertiaryContainer to "onTertiaryContainer",
            ColorScheme::background to "background", ColorScheme::onBackground to "onBackground",
            ColorScheme::surface to "surface", ColorScheme::onSurface to "onSurface",
            ColorScheme::surfaceVariant to "surfaceVariant", ColorScheme::onSurfaceVariant to "onSurfaceVariant",
            ColorScheme::surfaceTint to "surfaceTint",
            ColorScheme::inverseSurface to "inverseSurface", ColorScheme::inverseOnSurface to "inverseOnSurface",
            ColorScheme::error to "error", ColorScheme::onError to "onError",
            ColorScheme::errorContainer to "errorContainer", ColorScheme::onErrorContainer to "onErrorContainer",
            ColorScheme::outline to "outline", ColorScheme::outlineVariant to "outlineVariant",
            ColorScheme::scrim to "scrim",
            ColorScheme::surfaceBright to "surfaceBright", ColorScheme::surfaceContainer to "surfaceContainer",
            ColorScheme::surfaceContainerHigh to "surfaceContainerHigh",
            ColorScheme::surfaceContainerHighest to "surfaceContainerHighest",
            ColorScheme::surfaceContainerLow to "surfaceContainerLow",
            ColorScheme::surfaceContainerLowest to "surfaceContainerLowest",
            ColorScheme::surfaceDim to "surfaceDim",
            ColorScheme::primaryFixed to "primaryFixed", ColorScheme::primaryFixedDim to "primaryFixedDim",
            ColorScheme::onPrimaryFixed to "onPrimaryFixed", ColorScheme::onPrimaryFixedVariant to "onPrimaryFixedVariant",
            ColorScheme::secondaryFixed to "secondaryFixed", ColorScheme::secondaryFixedDim to "secondaryFixedDim",
            ColorScheme::onSecondaryFixed to "onSecondaryFixed", ColorScheme::onSecondaryFixedVariant to "onSecondaryFixedVariant",
            ColorScheme::tertiaryFixed to "tertiaryFixed", ColorScheme::tertiaryFixedDim to "tertiaryFixedDim",
            ColorScheme::onTertiaryFixed to "onTertiaryFixed", ColorScheme::onTertiaryFixedVariant to "onTertiaryFixedVariant",
        )
        for ((role, name) in roles) assertEquals(role.get(expected), role.get(actual), "$message ($name)")
    }

    /**
     * Dinamis tanpa skema wallpaper (dynamic=null, mis. di bawah Android 12): fallback HCT
     * TonalSpot dari seed 0xFF1D5867 — BUKAN skema dinamis wallpaper, dan tes ini mengatakannya
     * eksplisit lewat kesamaan dengan skema Kustom yang sama.
     */
    @Test fun dynamicWithoutWallpaperFallsBackToHctTonalSpot() {
        for (dark in listOf(false, true)) {
            val fallback = ThemeEngine.scheme(ThemeSpec(palette = ThemePalette.Dinamis), dark, dynamic = null)
            val expected = ThemeEngine.scheme(ThemeSpec(ThemePalette.Kustom, 0xFF1D5867.toInt(), ThemeStyle.TonalSpot, paper = false), dark)
            assertSameScheme(expected, fallback, "fallback Dinamis = HCT TonalSpot seed 0xFF1D5867, bukan wallpaper")
        }
    }

    @Test fun customThemesFromExtremeSeedsStayReadable() {
        val seeds = ThemeEngine.quickSeeds.map { it.toInt() } + listOf(0xFFFFFF00, 0xFFFF0000, 0xFF00FF00, 0xFFF4F4F4, 0xFF000000, 0xFF00E5FF).map { it.toInt() }
        for (seed in seeds) for (style in ThemeStyle.entries) for (paper in listOf(true, false)) for (dark in listOf(false, true)) {
            check("seed=%08X/${style.name}/paper=$paper".format(seed), ThemeSpec(ThemePalette.Kustom, seed, style, paper), dark)
        }
    }

    @Test fun handcraftedThemeIsUnchanged() {
        assertEquals(LightScheme, ThemeEngine.scheme(ThemeSpec.Default, dark = false))
        assertEquals(DarkScheme, ThemeEngine.scheme(ThemeSpec.Default, dark = true))
        val modules = ModuleColors(dark = false, spec = ThemeSpec.Default, primary = LightScheme.primary)
        assertEquals(TaskifyModule.Tasks.light, modules.accent(TaskifyModule.Tasks))
    }

    @Test fun paperKeepsTaskifySurfacesButTakesPaletteColors() {
        val forest = ThemeEngine.scheme(ThemeSpec(palette = ThemePalette.Hutan), dark = false)
        assertEquals(LightScheme.background, forest.background, "kertas krem tetap")
        assertNotEquals(LightScheme.primary, forest.primary, "warna utama dari palet")
        val graphite = ThemeEngine.scheme(ThemeSpec(palette = ThemePalette.Grafit), dark = false)
        assertNotEquals(LightScheme.background, graphite.background, "Grafit memakai permukaan sendiri")
    }

    @Test fun moduleAccentsKeepTheirIdentityAfterHarmonizing() {
        val spec = ThemeSpec(palette = ThemePalette.Lavender)
        val s = ThemeEngine.scheme(spec, dark = false)
        val modules = ModuleColors(false, spec, s.primary)
        // Keuangan tetap kehijauan, Sandi tetap kemerahan.
        val finance = modules.accent(TaskifyModule.Finance)
        val sandi = modules.accent(TaskifyModule.Sandi)
        assertTrue(finance.green > finance.red, "Keuangan tetap hijau")
        assertTrue(sandi.red > sandi.green && sandi.red > sandi.blue, "Sandi tetap merah")
    }
}
