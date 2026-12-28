package com.example.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CamelotWheel
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val WheelSheetBg = Color(0xFF101014)
private val WheelInnerCircle = Color(0xFF191920)
private val WheelHighlightEmerald = Color(0xFF1ED760)

/**
 * Interactive 24-segment Camelot Wheel sheet showing harmonic compatibility.
 * Outer ring = Major ('B'), Inner ring = Minor ('A').
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CamelotWheelSheet(
    initialKey: String? = "8A",
    compareKey: String? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCode by remember(initialKey) {
        mutableStateOf(CamelotWheel.getEntry(initialKey).code)
    }
    val selectedEntry = CamelotWheel.getEntry(selectedCode)
    val neighbors = remember(selectedCode) {
        CamelotWheel.compatibleNeighbors(selectedCode).toSet()
    }
    val comparison = remember(selectedCode, compareKey) {
        if (!compareKey.isNullOrBlank()) {
            CamelotWheel.evaluateCompatibility(selectedCode, compareKey)
        } else null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = WheelSheetBg,
        contentColor = Color.White,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .testTag("camelot_wheel_sheet"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.camelot_wheel_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(R.string.camelot_wheel_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFA7A7AE),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("camelot_wheel_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_collapse_menu),
                        tint = Color.White,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Interactive 24-segment Wheel Canvas
            Box(
                modifier = Modifier
                    .widthIn(max = 330.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("camelot_wheel_canvas")
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dx = offset.x - cx
                                val dy = offset.y - cy
                                val radius = hypot(dx, dy)
                                val maxR = kotlin.math.min(size.width, size.height).toFloat() / 2f - 8f
                                val innerR = maxR * 0.42f
                                val midR = maxR * 0.71f
                                if (radius < innerR || radius > maxR) return@detectTapGestures

                                // Segment 12 sits at top (-90°), proceeding clockwise: 1, 2, ... 11, 12
                                var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                                deg = (deg + 90f + 15f + 360f) % 360f
                                val index = (deg / 30f).toInt().coerceIn(0, 11)
                                val number = if (index == 0) 12 else index
                                val letter = if (radius >= midR) 'B' else 'A'
                                selectedCode = "$number$letter"
                            }
                        },
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = size.minDimension / 2f - 10f
                    val innerR = maxR * 0.42f
                    val midR = maxR * 0.71f
                    val outerRingThickness = maxR - midR
                    val innerRingThickness = midR - innerR

                    val labelPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = (maxR * 0.095f).coerceIn(22f, 36f)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                    }

                    for (slot in 0 until 12) {
                        val number = if (slot == 0) 12 else slot
                        val startAngle = -105f + slot * 30f
                        val sweep = 28.4f
                        val centerAngleRad = Math.toRadians((startAngle + sweep / 2f).toDouble())

                        // Outer Ring = Major ('B')
                        val codeB = "${number}B"
                        val entryB = CamelotWheel.getEntry(codeB)
                        val isSelectedB = codeB == selectedCode
                        val isNeighborB = codeB in neighbors
                        val isCompareB = codeB == compareKey?.uppercase()
                        val alphaB = when {
                            isSelectedB -> 1f
                            isNeighborB || isCompareB -> 0.88f
                            else -> 0.24f
                        }
                        val arcR_B = midR + outerRingThickness / 2f
                        drawArc(
                            color = entryB.color.copy(alpha = alphaB),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(cx - arcR_B, cy - arcR_B),
                            size = Size(arcR_B * 2f, arcR_B * 2f),
                            style = Stroke(width = outerRingThickness - 4f, cap = StrokeCap.Butt),
                        )
                        if (isSelectedB || isCompareB) {
                            drawArc(
                                color = if (isSelectedB) Color.White else WheelHighlightEmerald,
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(cx - arcR_B, cy - arcR_B),
                                size = Size(arcR_B * 2f, arcR_B * 2f),
                                style = Stroke(width = 4f),
                            )
                        }
                        val lxB = cx + (arcR_B * cos(centerAngleRad)).toFloat()
                        val lyB = cy + (arcR_B * sin(centerAngleRad)).toFloat() + labelPaint.textSize * 0.35f
                        labelPaint.color = if (isSelectedB || isNeighborB || isCompareB) {
                            android.graphics.Color.BLACK
                        } else {
                            android.graphics.Color.argb(170, 255, 255, 255)
                        }
                        drawContext.canvas.nativeCanvas.drawText(codeB, lxB, lyB, labelPaint)

                        // Inner Ring = Minor ('A')
                        val codeA = "${number}A"
                        val entryA = CamelotWheel.getEntry(codeA)
                        val isSelectedA = codeA == selectedCode
                        val isNeighborA = codeA in neighbors
                        val isCompareA = codeA == compareKey?.uppercase()
                        val alphaA = when {
                            isSelectedA -> 1f
                            isNeighborA || isCompareA -> 0.88f
                            else -> 0.24f
                        }
                        val arcR_A = innerR + innerRingThickness / 2f
                        drawArc(
                            color = entryA.color.copy(alpha = alphaA),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(cx - arcR_A, cy - arcR_A),
                            size = Size(arcR_A * 2f, arcR_A * 2f),
                            style = Stroke(width = innerRingThickness - 4f, cap = StrokeCap.Butt),
                        )
                        if (isSelectedA || isCompareA) {
                            drawArc(
                                color = if (isSelectedA) Color.White else WheelHighlightEmerald,
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(cx - arcR_A, cy - arcR_A),
                                size = Size(arcR_A * 2f, arcR_A * 2f),
                                style = Stroke(width = 4f),
                            )
                        }
                        val lxA = cx + (arcR_A * cos(centerAngleRad)).toFloat()
                        val lyA = cy + (arcR_A * sin(centerAngleRad)).toFloat() + labelPaint.textSize * 0.35f
                        labelPaint.color = if (isSelectedA || isNeighborA || isCompareA) {
                            android.graphics.Color.BLACK
                        } else {
                            android.graphics.Color.argb(170, 255, 255, 255)
                        }
                        drawContext.canvas.nativeCanvas.drawText(codeA, lxA, lyA, labelPaint)
                    }

                    // Center hub
                    drawCircle(color = WheelInnerCircle, radius = innerR - 6f, center = Offset(cx, cy))
                    drawCircle(
                        color = selectedEntry.color.copy(alpha = 0.65f),
                        radius = innerR - 8f,
                        center = Offset(cx, cy),
                        style = Stroke(width = 3f),
                    )
                }

                // Center readout
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = selectedEntry.code,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = selectedEntry.color,
                    )
                    Text(
                        text = selectedEntry.musicalKey,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = if (selectedEntry.letter == 'A') "Menor" else "Mayor",
                        fontSize = 11.sp,
                        color = Color(0xFFA7A7AE),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Compatible neighbors chips
            Text(
                text = stringResource(R.string.camelot_compatible_label),
                fontSize = 12.sp,
                color = Color(0xFFA7A7AE),
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                (listOf(selectedCode) + neighbors.toList()).forEach { code ->
                    val entry = CamelotWheel.getEntry(code)
                    val isMain = code == selectedCode
                    Surface(
                        onClick = { selectedCode = code },
                        shape = RoundedCornerShape(999.dp),
                        color = entry.color.copy(alpha = if (isMain) 1f else 0.24f),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${entry.code} · ${entry.musicalKey}",
                                color = if (isMain) Color.Black else entry.color,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }

            if (comparison != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = (if (comparison.isCompatible) WheelHighlightEmerald else Color(0xFFEF5350)).copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = comparison.label,
                        color = if (comparison.isCompatible) WheelHighlightEmerald else Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDot(color = Color.White, text = "Anillo exterior: Mayor (B)")
                LegendDot(color = Color(0xFFA7A7AE), text = "Interior: Menor (A)")
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Text(text = text, fontSize = 11.sp, color = Color(0xFFA7A7AE))
    }
}
