/**
 * BeatWave Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.beatwave.music.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatwave.music.LocalPlayerConnection
import com.beatwave.music.constants.AppleMusicLyricsBlurKey
import com.beatwave.music.lyrics.LyricsEntry
import com.beatwave.music.ui.screens.settings.LyricsPosition
import com.beatwave.music.utils.rememberPreference
import kotlinx.coroutines.isActive as coroutineIsActive
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

private val stickerRules: List<Pair<Regex, ImageVector>> = listOf(
    Regex("\\b(night|nights|moon|moonlight|midnight|dark|darkness|shadow|shadows|dream|dreams|sleep)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.DarkMode,
    Regex("\\b(star|stars|shine|shining|spark|sparkle|magic|glow|bright|angel|heaven|sky)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.AutoAwesome,
    Regex("\\b(love|heart|hearts|kiss|kissing|darling|baby|forever|mine|feel|feeling)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.Favorite,
    Regex("\\b(fire|flame|flames|burn|burning|hot|heat|wild|lit)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.LocalFireDepartment,
    Regex("\\b(rain|raining|tears|tear|cry|crying|ocean|sea|waves|wave|water|river|drown)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.WaterDrop,
    Regex("\\b(music|song|sing|singing|melody|dance|dancing|beat|rhythm|groove|vibe)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.MusicNote,
    Regex("\\b(sun|sunshine|sunny|morning|dawn|daylight|golden|summer|light)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.WbSunny,
    Regex("\\b(time|clock|hour|hours|minute|minutes|second|seconds|wait|waiting|late|yesterday|tomorrow)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.Schedule,
    Regex("\\b(wind|breeze|breath|breathe|air|fly|flying|wings|clouds|cloud|float)\\b", RegexOption.IGNORE_CASE) to Icons.Rounded.Air
)

/**
 * Resolves a single contextual micro-sticker icon for a lyric line using whole-word regex matching.
 */
fun resolveLyricSticker(text: String): ImageVector? {
    if (text.isBlank()) return null
    return stickerRules.firstOrNull { (regex, _) -> regex.containsMatchIn(text) }?.second
}

// ─── Cylinder geometry ──────────────────────────────────────────────────────────
//
// The three curves below are the whole optical model, kept as plain functions (rather
// than inline `when` blocks) so they can be checked without a Composition — this is the
// fiddliest, most refactor-prone part of the style.
//
// All three are asymptotic instead of stepped. The previous versions snapped to a new
// discrete value per row (tilt -3/-6/-10°, scale 1/0.82/0.70/...), which meant every
// scroll moved a line by a whole increment at once: the list read as snapping between
// poses rather than flowing through one continuous surface. An exponential falloff keeps
// neighbouring rows within a couple of degrees of another, and the animation's 400ms
// smear absorbs even that.

/** Tilt (degrees) a row approaches as it leaves the active line. */
internal const val MAX_CYLINDER_TILT = 11.5f

/**
 * Amount the row's height is foreshortened at full tilt. A flat plane rotated in X keeps
 * its apparent height; a cylinder's rows do not. This is what turns "each line tilts" into
 * "the lines are wrapped around something".
 */
private const val CYLINDER_FORESHORTEN = 0.10f

/** Camera distance, in density-independent units, for the perspective divide. */
private const val CYLINDER_CAMERA_DISTANCE = 12f

/**
 * Tilt for a row [distanceFromCurrent] rows away from the active line. Negative is above
 * the active line (already sung), positive below.
 */
internal fun fisheyeTiltFor(distanceFromCurrent: Int): Float {
    val magnitude = MAX_CYLINDER_TILT * (1f - exp(-abs(distanceFromCurrent) / 1.7f))
    return if (distanceFromCurrent < 0) -magnitude else magnitude
}

/**
 * Scale for a row [absorbedDistance] rows away from the active one. The floor matters:
 * a line five rows out still has to be readable as text, not just as a texture.
 */
internal fun fisheyeScaleFor(absDistance: Int): Float =
    0.56f + 0.44f * exp(-absDistance * 0.62f)

/**
 * Opacity for a row [absDistance] rows away from the active one. Falls faster than scale
 * so the eye is pulled to the centre without the outer rows disappearing entirely.
 */
internal fun fisheyeAlphaFor(absDistance: Int): Float =
    0.16f + 0.84f * exp(-absDistance * 0.5f)

/**
 * Frosted capsule opacity for the un-swept part of the word being sung.
 *
 * The capsule behind the active word is solid white, and the sweep fills it from the
 * left. If the un-swept part were left nearly transparent the dark text sitting on it
 * would fall to ~2:1 contrast for the first half of every word, which is exactly when
 * the eye is on it; 55% keeps the text legible while still showing what has been sung.
 */
private const val UNSWEPT_PILL_ALPHA = 0.55f

/** Soft shadow under every lyric glyph so white text survives a bright cover. */
private val LyricTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.45f),
    offset = Offset(0f, 1.5f),
    blurRadius = 8f,
)

/**
 * Fisheye Lyrics — clean cylindrical perspective with word-level pill highlights.
 *
 * Visual language (matches the reference video exactly):
 * ─────────────────────────────────────────────────────
 * 1. CLEAN CYLINDRICAL CURVATURE  — Asymptotic rotationX (max ±11.5°), a touch of
 *    vertical foreshortening, smooth scale/alpha falloff.  Pure optical-lens feel.
 *
 * 2. WORD-LEVEL PILL HIGHLIGHTS   — Each word transitions through three visual states:
 *    • UPCOMING   → plain text, slightly faded, no pill
 *    • ACTIVE     → bright WHITE pill, DARK text inside (#111111), filled left-to-right
 *    • SUNG       → frosted semi-transparent pill (white @ 22%), white text
 *
 * 3. LINE PROGRESSION             — The currently-singing line is centered and largest.
 *    Already-sung lines above keep their frosted pills. Future lines below are plain text.
 *    All geometry is continuous, so a scroll never snaps a line between two poses.
 *
 * 4. ROUNDED SOFT FONT            — Bold weight, generous letter spacing, fully-rounded
 *    pill corners (RoundedCornerShape(50%)) for the capsule shape.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FisheyeLyricsLine(
    entry: LyricsEntry,
    nextEntryTime: Long?,
    effectivePlaybackPosition: Long,
    lyricsOffset: Long = 0L,
    isSynced: Boolean,
    isActive: Boolean,
    distanceFromCurrent: Int,
    lyricsTextPosition: LyricsPosition,
    textColor: Color,
    showRomanized: Boolean,
    showTranslated: Boolean,
    textSize: Float,
    lineSpacing: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    isSelected: Boolean,
    isSelectionModeActive: Boolean,
    isAutoScrollActive: Boolean,
    expressiveAccent: Color,
    previousLineText: String? = null,
    modifier: Modifier = Modifier
) {
    val (appleMusicLyricsBlur) = rememberPreference(AppleMusicLyricsBlurKey, true)
    val absDistance = abs(distanceFromCurrent)
    val density = LocalDensity.current.density
    val isPastLine = distanceFromCurrent < 0 // already-sung line (above active)

    // ─── 1. Cylindrical rotationX ───────────────────────────────────────────
    // Gentle, continuous tilt: lines above tilt backward, lines below tilt forward.
    val targetRotationX = when {
        !isSynced || isSelectionModeActive || isActive -> 0f
        else -> fisheyeTiltFor(distanceFromCurrent)
    }

    val animatedRotationX by animateFloatAsState(
        targetValue = targetRotationX,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "fisheyeRotX"
    )

    // ─── 2. Scale progression ───────────────────────────────────────────────
    // Active line is largest. Scale decreases smoothly with distance.
    val targetScale = if (!isSynced || isSelectionModeActive) 1f else fisheyeScaleFor(absDistance)

    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        // No bounce on the line itself: a springy line scale makes the whole block of
        // text wobble on every line change, which fights the word-level pop below.
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 420f
        ),
        label = "fisheyeScale"
    )

    // ─── 3. Alpha falloff ───────────────────────────────────────────────────
    val targetAlpha = when {
        !isSynced || (isSelectionModeActive && isSelected) -> 1f
        else -> fisheyeAlphaFor(absDistance)
    }

    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 320),
        label = "fisheyeAlpha"
    )

    // ─── 4. Subtle progressive blur ─────────────────────────────────────────
    val targetBlur = if (!appleMusicLyricsBlur || !isAutoScrollActive || isActive || !isSynced || isSelectionModeActive) {
        0f
    } else {
        when (absDistance) {
            1 -> 0.5f
            2 -> 1.2f
            3 -> 2.0f
            else -> 3.0f
        }
    }

    val animatedBlur by animateFloatAsState(
        targetValue = targetBlur,
        animationSpec = tween(durationMillis = 400),
        label = "fisheyeBlur"
    )

    // ─── Timing data & 60fps position + wallTime interpolation ──────────────
    val playerConnection = LocalPlayerConnection.current
    var smoothPosition by remember { mutableLongStateOf(effectivePlaybackPosition) }
    var wallTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(isActive, lyricsOffset, playerConnection) {
        if (isActive && playerConnection != null) {
            // Track the last reported player position and use system clock elapsed
            // time to interpolate between ExoPlayer position updates (~200ms apart)
            // for true 60/120fps word-level pill fluidity and MetroLyrics wave motion.
            var lastPlayerPos = playerConnection.player.currentPosition
            var lastUpdateTime = System.currentTimeMillis()

            while (coroutineIsActive) {
                withFrameMillis {
                    val now = System.currentTimeMillis()
                    wallTime = now
                    val playerPos = playerConnection.player.currentPosition
                    val currentlyPlaying = playerConnection.player.isPlaying

                    if (playerPos != lastPlayerPos) {
                        lastPlayerPos = playerPos
                        lastUpdateTime = now
                    }

                    val elapsed = now - lastUpdateTime
                    smoothPosition = lastPlayerPos + lyricsOffset + (if (currentlyPlaying) elapsed else 0L)
                }
            }
        }
    }

    LaunchedEffect(effectivePlaybackPosition, isActive) {
        if (!isActive || playerConnection == null) {
            smoothPosition = effectivePlaybackPosition
        }
    }

    val duration = remember(entry.time, nextEntryTime) {
        if (nextEntryTime != null) nextEntryTime - entry.time else 4000L
    }

    val activeDuration = remember(duration) {
        (duration * 0.95).toLong().coerceAtLeast(300L)
    }

    // Word segmentation: precise word timestamps or proportional estimation
    val wordData = remember(entry.text, entry.words, activeDuration) {
        val isHindiText = com.beatwave.music.lyrics.LyricsUtils.isHindi(entry.text)
        if (!isHindiText && entry.words != null && entry.words.isNotEmpty()) {
            entry.words.map { word ->
                val wordStart = ((word.startTime * 1000).toLong() - entry.time).coerceAtLeast(0L)
                val wordEnd = ((word.endTime * 1000).toLong() - entry.time).coerceAtLeast(wordStart + 50L)
                Triple(word.text, wordStart, wordEnd)
            }
        } else {
            val words = entry.text.split(" ").filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                listOf(Triple(entry.text, 0L, activeDuration))
            } else {
                // Cap the proportional sweep window so long instrumental gaps don't stretch a single line's word highlight
                val sweepDuration = min(activeDuration, (words.size * 480L).coerceIn(1200L, 4800L))
                val totalChars = entry.text.length
                var accumulatedTime = 0L
                words.mapIndexed { index, word ->
                    val wordLength = word.length
                    val includeSpace = index < words.size - 1
                    val charCount = if (includeSpace) wordLength + 1 else wordLength
                    val wordStart = accumulatedTime
                    val wordDur = if (totalChars > 0) (sweepDuration * charCount.toFloat() / totalChars).toLong() else sweepDuration
                    val wordEnd = wordStart + wordDur
                    accumulatedTime += wordDur
                    Triple(word, wordStart, wordEnd)
                }
            }
        }
    }

    // ─── Vertical spacing ───────────────────────────────────────────────────
    // Constant across every line on purpose. The previous version gave the active line
    // a taller cell (5dp vs 1.5dp), so every line change re-measured the list and the
    // whole lyric block jumped by a few dp. Emphasis is already carried by scale and
    // opacity; the cell itself should not move.
    val lineVerticalPadding = (6f * lineSpacing.coerceIn(0.85f, 1.15f)).dp

    // Unblurred lines skip `blur()` entirely instead of asking for a 0dp RenderEffect:
    // it is a separate render layer per visible row, and two thirds of the rows are at
    // 0 blur most of the time.
    val blurModifier = if (animatedBlur > 0.05f) Modifier.blur(animatedBlur.dp) else Modifier

    // ─── Item modifier (cylindrical transform) ──────────────────────────────
    val itemModifier = modifier
        .fillMaxWidth()
        .graphicsLayer {
            this.cameraDistance = CYLINDER_CAMERA_DISTANCE * density
            this.rotationX = animatedRotationX
            // Foreshorten with the tilt so the rows read as a curved surface rather
            // than a stack of individually tilted planes.
            val foreshorten = 1f - CYLINDER_FORESHORTEN *
                (abs(animatedRotationX) / MAX_CYLINDER_TILT).coerceIn(0f, 1f)
            this.scaleX = animatedScale
            this.scaleY = animatedScale * foreshorten
            this.alpha = animatedAlpha
            this.transformOrigin = TransformOrigin.Center
        }
        .clip(RoundedCornerShape(14.dp))
        .combinedClickable(
            enabled = true,
            onClick = onClick,
            onLongClick = onLongClick
        )
        .background(
            if (isSelected && isSelectionModeActive)
                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
            else Color.Transparent
        )
        .padding(horizontal = 16.dp, vertical = lineVerticalPadding)
        .then(blurModifier)

    // ─── Text alignment ─────────────────────────────────────────────────────
    val agentAlignment = when {
        entry.isBackground -> Alignment.CenterHorizontally
        entry.agent == "v1" -> Alignment.Start
        entry.agent == "v2" -> Alignment.End
        entry.agent == "v1000" -> Alignment.CenterHorizontally
        lyricsTextPosition == LyricsPosition.RIGHT -> Alignment.End
        else -> Alignment.CenterHorizontally
    }

    val agentTextAlign = when {
        entry.isBackground -> TextAlign.Center
        entry.agent == "v1" -> TextAlign.Left
        entry.agent == "v2" -> TextAlign.Right
        entry.agent == "v1000" -> TextAlign.Center
        lyricsTextPosition == LyricsPosition.RIGHT -> TextAlign.Right
        else -> TextAlign.Center
    }

    // ─── Font sizing ────────────────────────────────────────────────────────
    // Active line uses a bolder, larger font; inactive uses slightly smaller
    val baseFontSize = (textSize * 1.18f).sp
    val baseLineHeight = (textSize * 1.38f * lineSpacing.coerceAtMost(1.2f)).sp

    // ─── Pill color palette ─────────────────────────────────────────────────
    val activePillBg = Color.White                     // solid white pill for active word
    val activePillText = Color(0xFF111111)              // near-black text inside active pill
    val sungPillBg = Color.White.copy(alpha = 0.22f)   // frosted glass pill for already-sung words
    val sungPillText = Color.White                      // white text inside frosted pill
    val upcomingText = Color.White.copy(alpha = 0.55f)  // faded text for upcoming words

    // ─── Contextual micro-sticker resolution (max 1 per line, anti-clutter) ─
    val lineSticker = remember(entry.text, entry.isBackground, previousLineText) {
        if (entry.isBackground) {
            null
        } else {
            val candidate = resolveLyricSticker(entry.text)
            val prevSticker = previousLineText?.let { resolveLyricSticker(it) }
            if (candidate != null && candidate != prevSticker) candidate else null
        }
    }
    val isShortLine = wordData.size <= 2
    val stickerScale by animateFloatAsState(
        targetValue = if (isActive) 1.05f else 0.85f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "stickerScale"
    )

    Column(
        modifier = itemModifier,
        horizontalAlignment = agentAlignment
    ) {
        // Short 1-2 word lines: render micro-sticker centered above the line
        if (lineSticker != null && isShortLine) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    // Fixed box: the sticker's emphasis comes from the animated scale,
                    // not from swapping dp sizes, which would re-measure the row every
                    // time the line became active.
                    .size(24.dp)
                    .graphicsLayer {
                        val stickerWaveY = if (isActive && wallTime > 0L) {
                            sin((wallTime * 0.0045f).toDouble()).toFloat() * 1.8f * density
                        } else 0f
                        this.translationY = stickerWaveY
                        this.scaleX = stickerScale
                        this.scaleY = stickerScale
                        this.transformOrigin = TransformOrigin.Center
                    }
                    .drawBehind {
                        if (!isActive) return@drawBehind
                        // A frosted disc so the glyph reads as a laid-on sticker rather
                        // than an icon lost in the artwork behind it.
                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = size.minDimension / 2f
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.16f),
                            radius = size.minDimension / 2f,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.75.dp.toPx())
                        )
                    }
            ) {
                Icon(
                    imageVector = lineSticker,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = if (isActive) 0.92f else 0.45f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(
                space = 5.dp,
                alignment = when (agentTextAlign) {
                    TextAlign.Center -> Alignment.CenterHorizontally
                    TextAlign.Right -> Alignment.End
                    else -> Alignment.CenterHorizontally
                }
            ),
            verticalArrangement = Arrangement.spacedBy(
                with(LocalDensity.current) { (textSize * 0.22f).sp.toDp() }
            )
        ) {
            wordData.forEachIndexed { wordIndex, (wordText, startRelative, endRelative) ->
                // Discrete word state via derivedStateOf so 60fps smoothPosition/wallTime
                // only drive graphicsLayer & drawBehind (zero per-frame recomposition).
                val wordState by remember(entry.time, startRelative, endRelative, isActive, isPastLine, isSynced) {
                    derivedStateOf {
                        val lineRelTime = (smoothPosition - entry.time).coerceAtLeast(0L)
                        when {
                            !isSynced || !isActive -> if (isPastLine && isSynced) 2 else 0
                            lineRelTime >= endRelative -> 2 // sung
                            lineRelTime >= startRelative -> 1 // singing
                            else -> 0 // upcoming
                        }
                    }
                }

                val isUpcoming = wordState == 0
                val isSinging = wordState == 1
                val isSung = wordState == 2

                // ── Pill background alpha ──
                val pillBgAlpha by animateFloatAsState(
                    targetValue = when {
                        !isSynced -> 0f
                        isActive && isSinging -> 1f      // bright white capsule during singing
                        isActive && isSung -> 0.22f      // frosted glass pill after sung
                        isActive && isUpcoming -> 0f     // no pill before singing
                        isPastLine -> 0.22f              // frosted glass on past lines
                        else -> 0f
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "pillBg"
                )

                // ── Capsule reveal: the pill inflates out of the word rather than
                //    fading in around it. Draw-phase only (see drawBehind below).
                val pillReveal by animateFloatAsState(
                    targetValue = if (isSynced && (isSinging || isSung || isPastLine)) 1f else 0f,
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = 760f
                    ),
                    label = "pillReveal"
                )

                // ── Soft luminous glow alpha for the active capsule pill ──
                val glowAlpha by animateFloatAsState(
                    targetValue = if (isSynced && isActive && isSinging) 1f else 0f,
                    animationSpec = tween(durationMillis = 180),
                    label = "pillGlow"
                )

                // ── Text color ──
                val targetWordColor = when {
                    !isSynced -> Color.White
                    isActive && isSinging -> activePillText
                    isActive && isSung -> sungPillText
                    isActive && isUpcoming -> upcomingText
                    isPastLine && isSynced -> Color.White.copy(alpha = 0.85f)
                    else -> upcomingText
                }
                val wordTextColor by animateColorAsState(
                    targetValue = targetWordColor,
                    animationSpec = tween(durationMillis = 150),
                    label = "wordTextColor"
                )

                // ── Word scale & vertical lift: smooth spring pop (1.05f) & subtle lift ──
                val wordScale by animateFloatAsState(
                    targetValue = if (isActive && isSinging) 1.05f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "wordScale"
                )
                val wordLiftPx by animateFloatAsState(
                    targetValue = if (isActive && isSinging) -1.5f * density else 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "wordLift"
                )

                // ── Render word with 60fps wobble, capsule reveal and karaoke fill ──
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val lineRelTime = (smoothPosition - entry.time).coerceAtLeast(0L)
                            val timeSinceStart = (lineRelTime - startRelative).toFloat()
                            // Attack-and-decay wobble when word is hit (~120ms rise, ~600ms decay)
                            val wobble = if (isSynced && isActive && timeSinceStart in 0f..720f) {
                                if (timeSinceStart < 120f) timeSinceStart / 120f
                                else (1f - (timeSinceStart - 120f) / 600f).coerceAtLeast(0f)
                            } else 0f

                            // Sinusoidal floating wave drift modulated by active/singing state
                            val waveEnvelope = when {
                                !isSynced || !isActive -> 0f
                                isSinging -> 1f
                                isSung -> 0.35f
                                else -> 0.18f
                            }
                            val waveY = if (isActive && wallTime > 0L) {
                                sin((wallTime * 0.0045f + wordIndex * 0.45f).toDouble()).toFloat() * 2.2f * density * waveEnvelope
                            } else 0f

                            this.translationY = wordLiftPx + waveY
                            // Uniform scale: the old 1.055/1.045 pair squashed each word
                            // by a different amount on each axis, which read as a glitch
                            // rather than a pop.
                            this.scaleX = wordScale * (1f + wobble * 0.05f)
                            this.scaleY = wordScale * (1f + wobble * 0.05f)
                            this.transformOrigin = TransformOrigin.Center
                        }
                        .drawBehind {
                            if (pillBgAlpha <= 0.01f && glowAlpha <= 0.01f) return@drawBehind

                            val reveal = pillReveal.coerceIn(0f, 1f)
                            // The capsule grows out of the word's own box instead of
                            // appearing at full size: 80% → 100% wide, 70% → 100% tall.
                            val pillWidth = size.width * (0.80f + 0.20f * reveal)
                            val pillHeight = size.height * (0.70f + 0.30f * reveal)
                            val pillLeft = (size.width - pillWidth) / 2f
                            val pillTop = (size.height - pillHeight) / 2f
                            val pillCorner = CornerRadius(pillHeight / 2f, pillHeight / 2f)
                            val alpha = pillBgAlpha * reveal

                            // 1. Contact shadow, so the capsule sits on the artwork
                            //    instead of floating inside it.
                            if (alpha > 0.02f) {
                                val drop = 1.5.dp.toPx()
                                drawRoundRect(
                                    color = Color.Black.copy(alpha = 0.18f * alpha),
                                    topLeft = Offset(pillLeft, pillTop + drop),
                                    size = Size(pillWidth, pillHeight),
                                    cornerRadius = pillCorner
                                )
                            }

                            // 2. Soft ambient glow halo, struck on the word's onset and
                            //    settling to a steady rim while it is sung.
                            if (glowAlpha > 0.01f) {
                                val lineRelTime = (smoothPosition - entry.time).coerceAtLeast(0L)
                                val sinceStart = (lineRelTime - startRelative).toFloat()
                                val strike = if (isSinging) {
                                    (1f - sinceStart / 420f).coerceIn(0f, 1f)
                                } else 0f
                                val bloom = glowAlpha * (0.55f + 0.45f * strike)
                                val spreadOuter = (3.5f + 2.5f * reveal).dp.toPx()
                                val spreadInner = (1.8f + 1.7f * reveal).dp.toPx()

                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.10f * bloom),
                                    topLeft = Offset(pillLeft - spreadOuter, pillTop - spreadOuter),
                                    size = Size(pillWidth + spreadOuter * 2f, pillHeight + spreadOuter * 2f),
                                    cornerRadius = CornerRadius(
                                        pillHeight / 2f + spreadOuter,
                                        pillHeight / 2f + spreadOuter
                                    )
                                )
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.20f * bloom),
                                    topLeft = Offset(pillLeft - spreadInner, pillTop - spreadInner),
                                    size = Size(pillWidth + spreadInner * 2f, pillHeight + spreadInner * 2f),
                                    cornerRadius = CornerRadius(
                                        pillHeight / 2f + spreadInner,
                                        pillHeight / 2f + spreadInner
                                    )
                                )
                            }

                            // 3. The capsule itself. While the word is being sung the
                            //    fill sweeps left-to-right with a soft edge; the
                            //    un-swept remainder stays at UNSWEPT_PILL_ALPHA so the
                            //    dark glyphs are readable for the whole word.
                            if (alpha > 0.01f) {
                                if (isActive && isSinging) {
                                    val lineRelTime = (smoothPosition - entry.time).coerceAtLeast(0L)
                                    val wordProgress = when {
                                        lineRelTime >= endRelative -> 1f
                                        lineRelTime <= startRelative -> 0f
                                        else -> ((lineRelTime - startRelative).toFloat() /
                                            (endRelative - startRelative).coerceAtLeast(1L)).coerceIn(0f, 1f)
                                    }
                                    // A soft edge of roughly one glyph height, expressed
                                    // as a fraction of the capsule it is crossing.
                                    val feather = (pillHeight * 0.9f / pillWidth.coerceAtLeast(1f))
                                        .coerceIn(0.06f, 0.4f)
                                    val sweepEdge = (wordProgress * (1f + feather)).coerceIn(0f, 1f)
                                    val sweepStart = (sweepEdge - feather).coerceAtLeast(0f)
                                    val swept = Color.White.copy(alpha = alpha)
                                    val unswept = Color.White.copy(alpha = alpha * UNSWEPT_PILL_ALPHA)

                                    drawRoundRect(
                                        brush = Brush.horizontalGradient(
                                            0f to swept,
                                            sweepStart to swept,
                                            sweepEdge to unswept,
                                            1f to unswept
                                        ),
                                        topLeft = Offset(pillLeft, pillTop),
                                        size = Size(pillWidth, pillHeight),
                                        cornerRadius = pillCorner
                                    )
                                } else {
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = alpha),
                                        topLeft = Offset(pillLeft, pillTop),
                                        size = Size(pillWidth, pillHeight),
                                        cornerRadius = pillCorner
                                    )
                                }
                            }
                        }
                        // Constant pill metrics for every word of a synced line. The old
                        // padding switched from 4dp to 10dp when a word started being
                        // sung, so the FlowRow re-flowed mid-line and every following
                        // word jumped sideways — the one really distracting glitch left
                        // in this style.
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = wordText,
                        fontSize = baseFontSize,
                        style = TextStyle(
                            color = wordTextColor,
                            fontWeight = if (isActive) FontWeight.Black else FontWeight.ExtraBold,
                            letterSpacing = 0.2.sp,
                            lineHeight = baseLineHeight,
                            textAlign = agentTextAlign,
                            shadow = LyricTextShadow
                        )
                    )
                }
            }

            // Longer lines: render micro-sticker cleanly inline at the end of the line
            if (lineSticker != null && !isShortLine) {
                // Constant size for the same reason as the short-line sticker: a dp
                // swap on activation re-measures the row mid-scroll.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .padding(start = 2.dp)
                        .size(18.dp)
                        .graphicsLayer {
                            val stickerWaveY = if (isActive && wallTime > 0L) {
                                sin((wallTime * 0.0045f + wordData.size * 0.45f).toDouble()).toFloat() * 2.2f * density
                            } else 0f
                            this.translationY = stickerWaveY
                            this.scaleX = stickerScale
                            this.scaleY = stickerScale
                            this.transformOrigin = TransformOrigin.Center
                        }
                ) {
                    Icon(
                        imageVector = lineSticker,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = if (isActive) 0.92f else 0.45f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // ─── Romanized text ─────────────────────────────────────────────────
        if (showRomanized) {
            val romanizedText by entry.romanizedTextFlow.collectAsState()
            romanizedText?.let { romanized ->
                Text(
                    text = romanized,
                    fontSize = (baseFontSize.value * 0.55f).sp,
                    color = Color.White.copy(alpha = if (isActive) 0.80f else 0.40f),
                    textAlign = agentTextAlign,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    modifier = Modifier.padding(top = 3.dp).fillMaxWidth(),
                    lineHeight = (baseFontSize.value * 0.55f * lineSpacing.coerceAtMost(1.2f)).sp,
                    style = TextStyle(shadow = LyricTextShadow)
                )
            }
        }

        // ─── Translated text ────────────────────────────────────────────────
        if (showTranslated) {
            val translatedText by entry.translatedTextFlow.collectAsState()
            translatedText?.let { translated ->
                Text(
                    text = translated,
                    fontSize = (baseFontSize.value * 0.60f).sp,
                    color = expressiveAccent.copy(alpha = if (isActive) 0.85f else 0.45f),
                    textAlign = agentTextAlign,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 3.dp).fillMaxWidth(),
                    lineHeight = (baseFontSize.value * 0.60f * lineSpacing.coerceAtMost(1.2f)).sp
                )
            }
        }
    }
}
