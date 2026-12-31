package com.framedmoto.camera.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.TextureView
import androidx.annotation.RequiresApi
import com.framedmoto.camera.data.EditRecipe
import com.framedmoto.camera.data.FrameStyle
import kotlin.math.pow

/**
 * GPU-accelerated live film look renderer using Android 13+ AGSL `RuntimeShader` +
 * `RenderEffect.createRuntimeShaderEffect`.
 *
 * Powers:
 * 1) Zero-copy 60 fps live film look preview directly on Camera2 `TextureView` (while
 *    saving untouched originals + non-destructive `EditRecipe`!).
 * 2) Instant 60 fps Film Lab preview updates on Light / Basic Color / Grading / Calibration /
 *    Vignette / Grain drags (CPU `FilmLabEngine` automatically handles HSL, Curves, Halation,
 *    Glow, Scratches, Dust, Motion Blur, Frames, Date Stamps & full-res exports).
 */
object FilmShaderRenderer {

    private const val AGSL_FILM_SHADER = """
        uniform shader inputImage;
        uniform float2 resolution;
        uniform float expMult;
        uniform float contrastFactor;
        uniform float tempShift;
        uniform float tintShift;
        uniform float satMult;
        uniform float vibAmt;
        uniform float fadeLift;
        uniform float blackShift;
        uniform float whiteShift;
        uniform float shadowShift;
        uniform float highlightShift;
        uniform float shTintLegacy;
        uniform float hiTintLegacy;
        uniform float isMono;
        uniform float3 shVec;
        uniform float3 midVec;
        uniform float3 hiVec;
        uniform float3 gradeLums;
        uniform float gradePivot;
        uniform float useGrading;
        uniform float vignetteAmt;
        uniform float grainAmt;

        half4 main(float2 coord) {
            half4 src = inputImage.eval(coord);
            float3 col = float3(src.r, src.g, src.b) * expMult;

            col.r += tempShift + tintShift * 0.5;
            col.g -= tintShift * 0.6;
            col.b -= tempShift - tintShift * 0.3;

            float luma = clamp(dot(col, float3(0.299, 0.587, 0.114)), 0.0, 1.5);
            float shMask = (1.0 - clamp(luma, 0.0, 1.0));
            shMask = shMask * shMask;
            float hiMask = clamp(luma, 0.0, 1.0);
            hiMask = hiMask * hiMask;

            float toneDelta = shadowShift * shMask + highlightShift * hiMask +
                blackShift * shMask * shMask + whiteShift * hiMask * hiMask;
            col += toneDelta;

            col.r += shTintLegacy * shMask * 0.9 + hiTintLegacy * hiMask * 0.95;
            col.g += shTintLegacy * shMask * 0.15 + hiTintLegacy * hiMask * 0.35;
            col.b -= shTintLegacy * shMask * 0.95 + hiTintLegacy * hiMask * 0.85;

            if (useGrading > 0.5) {
                float lc = clamp(luma, 0.0, 1.0);
                float wShRaw = clamp(1.0 - lc / gradePivot, 0.0, 1.0);
                float wSh = wShRaw * sqrt(wShRaw);
                float wHiRaw = clamp((lc - gradePivot) / max(0.05, 1.0 - gradePivot), 0.0, 1.0);
                float wHi = wHiRaw * sqrt(wHiRaw);
                float mDist = clamp(1.0 - abs(lc - gradePivot) / 0.48, 0.0, 1.0);
                float wMid = mDist * mDist * (3.0 - 2.0 * mDist);
                col += wSh * shVec + wMid * midVec + wHi * hiVec;
                col += wSh * gradeLums.x + wMid * gradeLums.y + wHi * gradeLums.z;
            }

            col = (col - 0.5) * contrastFactor + 0.5;

            if (isMono > 0.5) {
                float m = dot(col, float3(0.34, 0.52, 0.14));
                col = float3(m);
            } else {
                float maxC = max(col.r, max(col.g, col.b));
                float minC = min(col.r, min(col.g, col.b));
                float curSat = maxC > 0.001 ? (maxC - minC) / maxC : 0.0;
                float effSat = satMult + vibAmt * (1.0 - curSat);
                float gray = dot(col, float3(0.299, 0.587, 0.114));
                col = mix(float3(gray), col, effSat);
            }

            if (fadeLift > 0.0) {
                col = fadeLift + col * (1.0 - fadeLift * 1.15);
            }

            if (vignetteAmt > 0.01) {
                float2 uv = coord / max(resolution, float2(1.0)) - 0.5;
                float d = length(uv) * 1.45;
                float v = smoothstep(0.55, 1.15, d);
                col *= (1.0 - v * vignetteAmt * 0.72);
            }

            if (grainAmt > 0.01) {
                float n = fract(sin(dot(coord, float2(12.9898, 78.233))) * 43758.5453) * 2.0 - 1.0;
                float midW = 0.55 + 0.45 * clamp(1.0 - abs(clamp(luma, 0.0, 1.0) - 0.45) * 2.0, 0.0, 1.0);
                col += n * grainAmt * midW * 0.45;
            }

            col = clamp(col, 0.0, 1.0);
            return half4(col.r, col.g, col.b, src.a);
        }
    """

    private const val AGSL_LUT3D_SHADER = """
        uniform shader inputImage;
        uniform shader lutStrip;
        uniform float lutSize;
        uniform float mixAmt;

        half4 sampleSlice(float r, float g, float bSlice, float maxIdx) {
            float x = bSlice * lutSize + r * maxIdx + 0.5;
            float y = g * maxIdx + 0.5;
            return lutStrip.eval(float2(x, y));
        }

        half4 main(float2 coord) {
            half4 src = inputImage.eval(coord);
            float3 col = clamp(float3(src.r, src.g, src.b), 0.0, 1.0);
            float maxIdx = lutSize - 1.0;
            float bScaled = col.b * maxIdx;
            float b0 = floor(bScaled);
            float b1 = min(b0 + 1.0, maxIdx);
            float bf = bScaled - b0;
            half4 c0 = sampleSlice(col.r, col.g, b0, maxIdx);
            half4 c1 = sampleSlice(col.r, col.g, b1, maxIdx);
            float3 graded = mix(float3(c0.r, c0.g, c0.b), float3(c1.r, c1.g, c1.b), bf);
            float3 outCol = mix(col, graded, clamp(mixAmt, 0.0, 1.0));
            return half4(outCol.r, outCol.g, outCol.b, src.a);
        }
    """

    /** Builds an API 33+ AGSL GPU 3D LUT RenderEffect using a horizontal `(N*N) × N` strip bitmap. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun buildLutRenderEffect(lutStrip: Bitmap, lutSize: Int, strength: Float): RenderEffect {
        val shader = RuntimeShader(AGSL_LUT3D_SHADER)
        val stripShader = BitmapShader(lutStrip, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setInputShader("lutStrip", stripShader)
        shader.setFloatUniform("lutSize", lutSize.coerceIn(2, 65).toFloat())
        shader.setFloatUniform("mixAmt", strength.coerceIn(0f, 1f))
        return RenderEffect.createRuntimeShaderEffect(shader, "inputImage")
    }

    /** True when the recipe can be rendered 100% accurately via our live GPU AGSL shader. */
    fun canUseGpuPreview(recipe: EditRecipe): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return recipe.hsl.isNeutral &&
            recipe.curves.isNeutral &&
            recipe.calibration.isNeutral &&
            recipe.halation <= 0.01f &&
            recipe.glow <= 0.01f &&
            recipe.lightLeak <= 0.01f &&
            recipe.scratches <= 0.01f &&
            recipe.dust <= 0.01f &&
            recipe.motionBlur <= 0.01f &&
            recipe.subjectPop < 0.02f &&
            recipe.frameStyle == FrameStyle.PLAIN &&
            !recipe.showDateStamp
    }

    /** Creates an AGSL `RenderEffect` on API 33+ for instant zero-copy preview. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun buildRenderEffect(recipe: EditRecipe, widthPx: Float, heightPx: Float): RenderEffect {
        val shader = RuntimeShader(AGSL_FILM_SHADER)
        val expMult = 2.0.pow(recipe.exposure.toDouble() * 1.65).toFloat()
        val contrastFactor = (1f + recipe.contrast * 0.72f).coerceIn(0.35f, 1.95f)
        val satMult = (1f + recipe.saturation * 0.85f).coerceIn(0f, 2.0f)
        val shVec = FilmLabEngine.wheelToRgbOffset(recipe.shadowsGrade)
        val midVec = FilmLabEngine.wheelToRgbOffset(recipe.midtonesGrade)
        val hiVec = FilmLabEngine.wheelToRgbOffset(recipe.highlightsGrade)
        val pivot = (0.5f - recipe.gradingBalance * 0.22f).coerceIn(0.24f, 0.76f)

        shader.setFloatUniform("resolution", widthPx.coerceAtLeast(1f), heightPx.coerceAtLeast(1f))
        shader.setFloatUniform("expMult", expMult)
        shader.setFloatUniform("contrastFactor", contrastFactor)
        shader.setFloatUniform("tempShift", recipe.temperature * 0.16f)
        shader.setFloatUniform("tintShift", recipe.tint * 0.12f)
        shader.setFloatUniform("satMult", satMult)
        shader.setFloatUniform("vibAmt", recipe.vibrance * 0.55f)
        shader.setFloatUniform("fadeLift", recipe.fade * 0.18f)
        shader.setFloatUniform("blackShift", recipe.blacks * 0.16f)
        shader.setFloatUniform("whiteShift", recipe.whites * 0.16f)
        shader.setFloatUniform("shadowShift", recipe.shadows * 0.28f)
        shader.setFloatUniform("highlightShift", recipe.highlights * 0.28f)
        shader.setFloatUniform("shTintLegacy", recipe.shadowTint * 0.14f)
        shader.setFloatUniform("hiTintLegacy", recipe.highlightTint * 0.14f)
        shader.setFloatUniform("isMono", if (recipe.isMonochrome) 1f else 0f)
        shader.setFloatUniform("shVec", shVec[0], shVec[1], shVec[2])
        shader.setFloatUniform("midVec", midVec[0], midVec[1], midVec[2])
        shader.setFloatUniform("hiVec", hiVec[0], hiVec[1], hiVec[2])
        shader.setFloatUniform(
            "gradeLums",
            recipe.shadowsGrade.lum * 0.16f,
            recipe.midtonesGrade.lum * 0.16f,
            recipe.highlightsGrade.lum * 0.16f
        )
        shader.setFloatUniform("gradePivot", pivot)
        shader.setFloatUniform("useGrading", if (recipe.hasColorGrading) 1f else 0f)
        shader.setFloatUniform("vignetteAmt", recipe.vignette)
        shader.setFloatUniform("grainAmt", recipe.grain * 0.20f)

        return RenderEffect.createRuntimeShaderEffect(shader, "inputImage")
    }

    /**
     * Applies a real-time GPU film look preview directly on a `TextureView` (zero-copy!).
     * Passing `null` or the neutral `natural` look clears the effect cleanly.
     */
    fun applyToTextureView(view: TextureView, recipe: EditRecipe?) {
        if (recipe == null || recipe.isDefaultEdits) {
            view.setRenderEffect(null)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val w = view.width.coerceAtLeast(1080).toFloat()
            val h = view.height.coerceAtLeast(1440).toFloat()
            val effect = runCatching { buildRenderEffect(recipe, w, h) }.getOrNull()
            view.setRenderEffect(effect)
        } else {
            // API 31-32 ColorMatrix fallback for live camera preview
            val cm = ColorMatrix()
            if (recipe.isMonochrome) {
                cm.setSaturation(0f)
            } else {
                cm.setSaturation((1f + recipe.saturation * 0.85f + recipe.vibrance * 0.35f).coerceIn(0f, 2f))
            }
            val exp = 2.0.pow(recipe.exposure.toDouble() * 1.4).toFloat()
            val rScale = (exp * (1f + recipe.temperature * 0.14f)).coerceIn(0.4f, 1.8f)
            val gScale = (exp * (1f - recipe.tint * 0.08f)).coerceIn(0.4f, 1.8f)
            val bScale = (exp * (1f - recipe.temperature * 0.14f)).coerceIn(0.4f, 1.8f)
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        rScale, 0f, 0f, 0f, recipe.fade * 28f,
                        0f, gScale, 0f, 0f, recipe.fade * 28f,
                        0f, 0f, bScale, 0f, recipe.fade * 28f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            view.setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)))
        }
    }
}
