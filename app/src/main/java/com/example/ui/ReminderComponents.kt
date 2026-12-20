package com.example.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.NotificationScheduler
import com.example.reminder.MonthlyMode
import com.example.reminder.RecurrenceRule
import com.example.reminder.RepeatEndType
import com.example.reminder.RepeatUnit
import com.example.ui.theme.LocalAppDarkTheme
import java.util.Calendar

/**
 * Google Tasks-inspired reminder stamps displayed below each note card on the All Notes page
 * and inside the Note Editor (both View and Edit modes).
 */
@Composable
fun ReminderStampsColumn(
    scheduledTime: Long?,
    repeatFrequency: String?,
    repeatIntervalMinutes: Int? = null,
    repeatUntilTime: Long? = null,
    onTimeClick: (() -> Unit)? = null,
    onRepeatClick: (() -> Unit)? = null,
    onClearRepeat: (() -> Unit)? = null,
    onClearAll: (() -> Unit)? = null,
    compact: Boolean = false,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    if (scheduledTime == null && !RecurrenceRule.isRepeating(repeatFrequency)) return

    val rule = remember(repeatFrequency, repeatIntervalMinutes, repeatUntilTime, scheduledTime) {
        RecurrenceRule.decode(
            rawFrequency = repeatFrequency,
            legacyIntervalMinutes = repeatIntervalMinutes,
            legacyUntilTime = repeatUntilTime,
            anchorTime = scheduledTime
        )
    }

    val iconSize = if (compact) 13.dp else 16.dp
    val iconTint = contentColor.copy(alpha = 0.68f)
    val borderColor = contentColor.copy(alpha = 0.28f)
    val textColor = contentColor.copy(alpha = 0.88f)
    val verticalSpacing = if (compact) 4.dp else 6.dp
    val horizontalGap = if (compact) 5.dp else 8.dp
    val pillPaddingH = if (compact) 7.dp else 10.dp
    val pillPaddingV = if (compact) 2.5.dp else 4.dp
    val pillShape = RoundedCornerShape(if (compact) 6.dp else 8.dp)
    val textStyle = if (compact) {
        MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
    } else {
        MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(verticalSpacing)
    ) {
        // 1. Next Reminder Date & Time Stamp: (clock) [Sun, 20 Dec, 2:55 pm]
        if (scheduledTime != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(horizontalGap),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = "Next reminder",
                    tint = iconTint,
                    modifier = Modifier.size(iconSize)
                )

                val chipModifier = if (onTimeClick != null) {
                    Modifier
                        .clip(pillShape)
                        .clickable(onClick = onTimeClick)
                        .testTag("reminder_time_stamp_pill")
                } else {
                    Modifier.testTag("reminder_time_stamp_pill")
                }

                Surface(
                    shape = pillShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = chipModifier
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = pillPaddingH,
                            end = if (onClearAll != null) 4.dp else pillPaddingH,
                            top = pillPaddingV,
                            bottom = pillPaddingV
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = RecurrenceRule.formatStampDateTime(scheduledTime),
                            style = textStyle,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (onClearAll != null) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear reminder",
                                tint = iconTint,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(if (compact) 14.dp else 18.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onClearAll)
                                    .testTag("reminder_clear_time_btn")
                            )
                        }
                    }
                }
            }
        }

        // 2. Repeating Rule Stamp: (repeat) [Weekly on Sun, Sat, 2:55 pm  x]
        if (rule != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(horizontalGap),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Repeat,
                    contentDescription = "Repeating schedule",
                    tint = iconTint,
                    modifier = Modifier.size(iconSize)
                )

                val repeatChipModifier = if (onRepeatClick != null) {
                    Modifier
                        .weight(1f, fill = false)
                        .clip(pillShape)
                        .clickable(onClick = onRepeatClick)
                        .testTag("reminder_repeat_stamp_pill")
                } else {
                    Modifier
                        .weight(1f, fill = false)
                        .testTag("reminder_repeat_stamp_pill")
                }

                Surface(
                    shape = pillShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = repeatChipModifier
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = pillPaddingH,
                            end = if (onClearRepeat != null) 4.dp else pillPaddingH,
                            top = pillPaddingV,
                            bottom = pillPaddingV
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = RecurrenceRule.formatRepeatSummary(
                                rule = rule,
                                includeTime = !compact,
                                includeEnd = false
                            ),
                            style = textStyle,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (onClearRepeat != null) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove repeat",
                                tint = iconTint,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(if (compact) 14.dp else 18.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onClearRepeat)
                                    .testTag("reminder_clear_repeat_btn")
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Unified scheduling configuration card used by both NoteEditorDialog and ShareActivity.
 */
@Composable
fun ScheduleConfigSection(
    scheduledTime: Long?,
    repeatFrequency: String,
    repeatIntervalMinutes: Int?,
    repeatUntilTime: Long?,
    isImmediate: Boolean,
    isPersistentNotification: Boolean,
    onScheduledTimeChange: (Long?) -> Unit,
    onRepeatChange: (encodedFrequency: String, intervalMinutes: Int?, untilTime: Long?) -> Unit,
    onImmediateChange: (Boolean) -> Unit,
    onPersistentChange: (Boolean) -> Unit,
    onOpenRepeatsDialog: () -> Unit,
    onClearSchedule: () -> Unit,
    onDialogTextColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val context = LocalContext.current
    val isDark = LocalAppDarkTheme.current
    val pickerTheme = if (isDark) {
        android.R.style.Theme_DeviceDefault_Dialog_Alert
    } else {
        android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    }
    val exactAlarmAllowed = remember(scheduledTime) { NotificationScheduler.canScheduleExactAlarms(context) }

    val decodedRule = remember(repeatFrequency, repeatIntervalMinutes, repeatUntilTime, scheduledTime) {
        RecurrenceRule.decode(
            rawFrequency = repeatFrequency,
            legacyIntervalMinutes = repeatIntervalMinutes,
            legacyUntilTime = repeatUntilTime,
            anchorTime = scheduledTime
        )
    }

    val openDateTimePicker: () -> Unit = {
        val baseMillis = scheduledTime ?: defaultNextHourMillis()
        val calendar = Calendar.getInstance().apply { timeInMillis = baseMillis }
        DatePickerDialog(
            context,
            pickerTheme,
            { _, year, month, dayOfMonth ->
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month)
                calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                TimePickerDialog(
                    context,
                    pickerTheme,
                    { _, hourOfDay, minute ->
                        calendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
                        calendar.set(Calendar.MINUTE, minute)
                        calendar.set(Calendar.SECOND, 0)
                        calendar.set(Calendar.MILLISECOND, 0)
                        val picked = calendar.timeInMillis
                        onImmediateChange(false)
                        onScheduledTimeChange(picked)
                        // If a repeat rule exists, keep its time-of-day and start synced when appropriate
                        if (decodedRule != null) {
                            val synced = decodedRule.copy(
                                hourOfDay = hourOfDay,
                                minuteOfHour = minute,
                                startDateMillis = picked
                            )
                            onRepeatChange(synced.encode(), synced.legacyIntervalMinutes(), synced.legacyUntilTime())
                        }
                    },
                    calendar.get(Calendar.HOUR_OF_DAY),
                    calendar.get(Calendar.MINUTE),
                    false
                ).show()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Reminder",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                TextButton(
                    onClick = onClearSchedule,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("schedule_clear_all_btn")
                ) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Exact alarm permission notice for Android 12+
            if (!exactAlarmAllowed) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AlarmOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Allow Alarms & Reminders for exact on-time alerts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { NotificationScheduler.openExactAlarmSettings(context) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Enable", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Date & Time Stamp Selector (Google Tasks style)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = "Date and time",
                    tint = onDialogTextColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (!isImmediate && scheduledTime != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        Color.Transparent
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (!isImmediate && scheduledTime != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            onDialogTextColor.copy(alpha = 0.35f)
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { openDateTimePicker() }
                        .testTag("schedule_date_time_btn")
                ) {
                    Text(
                        text = when {
                            isImmediate -> "Immediate Push on Save"
                            scheduledTime != null -> RecurrenceRule.formatStampDateTime(scheduledTime)
                            else -> "Set date & time"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (!isImmediate && scheduledTime != null) MaterialTheme.colorScheme.primary else onDialogTextColor.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            // Repeat Stamp Selector (Google Tasks style with 'x' to clear)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Repeat,
                    contentDescription = "Repeat",
                    tint = if (decodedRule != null) MaterialTheme.colorScheme.primary else onDialogTextColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (decodedRule != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        Color.Transparent
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (decodedRule != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            onDialogTextColor.copy(alpha = 0.35f)
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenRepeatsDialog() }
                        .testTag("schedule_repeat_btn")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 12.dp,
                                end = if (decodedRule != null) 4.dp else 12.dp,
                                top = if (decodedRule != null) 4.dp else 10.dp,
                                bottom = if (decodedRule != null) 4.dp else 10.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (decodedRule != null) {
                                RecurrenceRule.formatRepeatSummary(decodedRule, includeTime = true, includeEnd = true)
                            } else {
                                "Does not repeat"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (decodedRule != null) MaterialTheme.colorScheme.primary else onDialogTextColor.copy(alpha = 0.75f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (decodedRule != null) {
                            IconButton(
                                onClick = { onRepeatChange("once", null, null) },
                                modifier = Modifier.testTag("schedule_clear_repeat_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove repeat",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Immediate Push Toggle Button
            OutlinedButton(
                onClick = {
                    val next = !isImmediate
                    onImmediateChange(next)
                    if (next) {
                        onScheduledTimeChange(System.currentTimeMillis() + 1000L)
                    } else {
                        onScheduledTimeChange(defaultNextHourMillis())
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("schedule_immediate_btn"),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isImmediate) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent,
                    contentColor = if (isImmediate) MaterialTheme.colorScheme.primary else onDialogTextColor.copy(alpha = 0.85f)
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isImmediate) MaterialTheme.colorScheme.primary else onDialogTextColor.copy(alpha = 0.3f)
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = if (isImmediate) Icons.Default.Check else Icons.Default.FlashOn,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Immediate Push on Save",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isImmediate) FontWeight.Bold else FontWeight.Medium
                )
            }

            // Notification Type (Normal / Persistent) — stacked full-width so both options fit cleanly at any UI scale
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Notification Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = onDialogTextColor.copy(alpha = 0.72f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp)
                        )
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isNormal = !isPersistentNotification
                    NotificationTypePill(
                        label = "Normal",
                        icon = Icons.Default.Notifications,
                        selected = isNormal,
                        onClick = { onPersistentChange(false) },
                        testTag = "notification_type_normal",
                        modifier = Modifier.weight(1f)
                    )
                    NotificationTypePill(
                        label = "Persistent",
                        icon = Icons.Default.PushPin,
                        selected = isPersistentNotification,
                        onClick = { onPersistentChange(true) },
                        testTag = "notification_type_persistent",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationTypePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "notifTypePillBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(200, easing = FastOutSlowInEasing),
        label = "notifTypePillFg"
    )
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(14.dp), tint = fg)
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Full-screen Google Tasks-inspired "Repeats" configuration dialog.
 * Supports: Every N [minute/hour/day/week/month/year], weekday multi-select circles,
 * monthly day-of-month vs nth-weekday mode, Set time, Starts date, and Ends (Never / On date / After N occurrences).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RepeatsConfigDialog(
    initialRule: RecurrenceRule?,
    anchorTimeMillis: Long?,
    onDismiss: () -> Unit,
    onDone: (rule: RecurrenceRule, nextTriggerMillis: Long) -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalAppDarkTheme.current
    val pickerTheme = if (isDark) {
        android.R.style.Theme_DeviceDefault_Dialog_Alert
    } else {
        android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    }
    val baseStart = remember(initialRule, anchorTimeMillis) {
        initialRule?.startDateMillis ?: anchorTimeMillis ?: defaultNextHourMillis()
    }
    val baseCal = remember(baseStart) { Calendar.getInstance().apply { timeInMillis = baseStart } }

    var intervalText by remember { mutableStateOf((initialRule?.interval ?: 1).toString()) }
    var unit by remember { mutableStateOf(initialRule?.unit ?: RepeatUnit.WEEK) }
    var showUnitMenu by remember { mutableStateOf(false) }

    var selectedDays by remember {
        mutableStateOf(
            if (!initialRule?.daysOfWeek.isNullOrEmpty()) initialRule!!.daysOfWeek
            else setOf(baseCal.get(Calendar.DAY_OF_WEEK))
        )
    }
    var monthlyMode by remember { mutableStateOf(initialRule?.monthlyMode ?: MonthlyMode.DAY_OF_MONTH) }

    var hasExplicitTime by remember {
        mutableStateOf(initialRule?.hourOfDay != null || anchorTimeMillis != null)
    }
    var hourOfDay by remember {
        mutableIntStateOf(initialRule?.hourOfDay ?: baseCal.get(Calendar.HOUR_OF_DAY))
    }
    var minuteOfHour by remember {
        mutableIntStateOf(initialRule?.minuteOfHour ?: baseCal.get(Calendar.MINUTE))
    }

    var startDateMillis by remember { mutableStateOf(baseStart) }

    var endType by remember { mutableStateOf(initialRule?.endType ?: RepeatEndType.NEVER) }
    val defaultEndMillis = remember(baseStart) {
        Calendar.getInstance().apply {
            timeInMillis = baseStart
            add(Calendar.MONTH, 3)
        }.timeInMillis
    }
    var endDateMillis by remember { mutableStateOf(initialRule?.endDateMillis ?: defaultEndMillis) }
    var occurrencesText by remember { mutableStateOf((initialRule?.maxOccurrences ?: 13).toString()) }

    val intervalVal = intervalText.toIntOrNull()?.coerceIn(1, 999) ?: 1

    val scaledDensity = LocalDensity.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalDensity provides scaledDensity) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("repeats_back_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Text(
                            text = "Repeats",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TextButton(
                        onClick = {
                            val parsedInterval = intervalText.toIntOrNull()?.coerceIn(1, 999) ?: 1
                            val parsedCount = occurrencesText.toIntOrNull()?.coerceIn(1, 999) ?: 13
                            val safeDays = if (unit == RepeatUnit.WEEK && selectedDays.isEmpty()) {
                                setOf(Calendar.getInstance().apply { timeInMillis = startDateMillis }.get(Calendar.DAY_OF_WEEK))
                            } else {
                                selectedDays
                            }
                            val builtRule = RecurrenceRule(
                                interval = parsedInterval,
                                unit = unit,
                                daysOfWeek = safeDays,
                                monthlyMode = monthlyMode,
                                hourOfDay = hourOfDay,
                                minuteOfHour = minuteOfHour,
                                startDateMillis = startDateMillis,
                                endType = endType,
                                endDateMillis = if (endType == RepeatEndType.ON_DATE) endDateMillis else null,
                                maxOccurrences = if (endType == RepeatEndType.AFTER_OCCURRENCES) parsedCount else null,
                                completedOccurrences = 0
                            ).normalized()

                            val firstTrigger = RecurrenceRule.computeFirstTrigger(builtRule)
                                ?: Calendar.getInstance().apply {
                                    timeInMillis = startDateMillis
                                    set(Calendar.HOUR_OF_DAY, hourOfDay)
                                    set(Calendar.MINUTE, minuteOfHour)
                                    set(Calendar.SECOND, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }.timeInMillis

                            onDone(builtRule, firstTrigger)
                        },
                        modifier = Modifier.testTag("repeats_done_btn")
                    ) {
                        Text(
                            text = "Done",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
            ) {
                // ==================== SECTION 1: EVERY ====================
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Every",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Numeric Interval Box
                        Box(
                            modifier = Modifier
                                .width(58.dp)
                                .height(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                    RoundedCornerShape(8.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            BasicTextField(
                                value = intervalText,
                                onValueChange = { newVal ->
                                    intervalText = newVal.filter { it.isDigit() }.take(3)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp)
                                    .testTag("repeats_interval_input")
                            )
                        }

                        // Unit Dropdown Box
                        Box(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { showUnitMenu = true }
                                    .padding(horizontal = 12.dp)
                                    .testTag("repeats_unit_dropdown"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = unit.labelFor(intervalVal),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = "Select unit",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            DropdownMenu(
                                expanded = showUnitMenu,
                                onDismissRequest = { showUnitMenu = false }
                            ) {
                                RepeatUnit.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = option.labelFor(intervalVal),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (option == unit) FontWeight.Bold else FontWeight.Normal,
                                                color = if (option == unit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = {
                                            unit = option
                                            if (option == RepeatUnit.WEEK && selectedDays.isEmpty()) {
                                                val dow = Calendar.getInstance().apply { timeInMillis = startDateMillis }.get(Calendar.DAY_OF_WEEK)
                                                selectedDays = setOf(dow)
                                            }
                                            showUnitMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Weekday Multi-Select Circles (responsive so all 7 circles fit at any UI scale)
                    AnimatedVisibility(
                        visible = unit == RepeatUnit.WEEK,
                        enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                        exit = shrinkVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(140))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RecurrenceRule.WEEKDAY_ORDER.forEach { dow ->
                                val isSelected = dow in selectedDays
                                val circleBg by animateColorAsState(
                                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                                    label = "dowCircleBg_$dow"
                                )
                                val circleBorder by animateColorAsState(
                                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                                    label = "dowCircleBorder_$dow"
                                )
                                val circleText by animateColorAsState(
                                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                                    label = "dowCircleText_$dow"
                                )

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            selectedDays = if (isSelected) {
                                                // Always keep at least one weekday selected
                                                if (selectedDays.size > 1) selectedDays - dow else selectedDays
                                            } else {
                                                selectedDays + dow
                                            }
                                        }
                                        .testTag("repeats_day_$dow"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 36.dp)
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(CircleShape)
                                            .background(circleBg)
                                            .border(1.dp, circleBorder, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = RecurrenceRule.dayInitial(dow),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = circleText,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Monthly mode selector (wraps cleanly at larger UI scales)
                    AnimatedVisibility(
                        visible = unit == RepeatUnit.MONTH,
                        enter = expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                        exit = shrinkVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(140))
                    ) {
                        val dom = remember(startDateMillis) {
                            Calendar.getInstance().apply { timeInMillis = startDateMillis }.get(Calendar.DAY_OF_MONTH)
                        }
                        val nthLabel = remember(startDateMillis) {
                            RecurrenceRule.describeMonthlyNthWeekday(startDateMillis)
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = monthlyMode == MonthlyMode.DAY_OF_MONTH,
                                onClick = { monthlyMode = MonthlyMode.DAY_OF_MONTH },
                                label = { Text("On day $dom", style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("repeats_monthly_day")
                            )
                            FilterChip(
                                selected = monthlyMode == MonthlyMode.NTH_WEEKDAY,
                                onClick = { monthlyMode = MonthlyMode.NTH_WEEKDAY },
                                label = { Text("On $nthLabel", style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("repeats_monthly_nth")
                            )
                        }
                    }

                    // Set Time Box (matches Google Tasks full-width outlined box)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                TimePickerDialog(
                                    context,
                                    pickerTheme,
                                    { _, h, m ->
                                        hourOfDay = h
                                        minuteOfHour = m
                                        hasExplicitTime = true
                                    },
                                    hourOfDay,
                                    minuteOfHour,
                                    false
                                ).show()
                            }
                            .padding(horizontal = 12.dp)
                            .testTag("repeats_set_time_btn"),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = if (hasExplicitTime) {
                                RecurrenceRule.formatTimeOfDay(hourOfDay, minuteOfHour)
                            } else {
                                "Set time"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (hasExplicitTime) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // ==================== SECTION 2: STARTS ====================
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Starts",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                showDatePicker(context, startDateMillis, pickerTheme) { pickedMillis ->
                                    startDateMillis = pickedMillis
                                }
                            }
                            .padding(horizontal = 12.dp)
                            .testTag("repeats_starts_date_btn"),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = RecurrenceRule.formatStartsDate(startDateMillis),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // ==================== SECTION 3: ENDS ====================
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Ends",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    // Option 1: Never
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { endType = RepeatEndType.NEVER }
                            .padding(vertical = 2.dp)
                            .testTag("repeats_end_never"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = endType == RepeatEndType.NEVER,
                            onClick = { endType = RepeatEndType.NEVER }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Never",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    // Option 2: On [date]
                    val isEndOn = endType == RepeatEndType.ON_DATE
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                endType = RepeatEndType.ON_DATE
                                showDatePicker(context, endDateMillis, pickerTheme) { picked ->
                                    endDateMillis = picked
                                }
                            }
                            .padding(vertical = 2.dp)
                            .testTag("repeats_end_on"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isEndOn,
                            onClick = { endType = RepeatEndType.ON_DATE }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "On",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (isEndOn) 1f else 0.7f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .alpha(if (isEndOn) 1f else 0.55f)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (isEndOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    endType = RepeatEndType.ON_DATE
                                    showDatePicker(context, endDateMillis, pickerTheme) { picked ->
                                        endDateMillis = picked
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = RecurrenceRule.formatEndDate(endDateMillis),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Option 3: After [N] occurrences
                    val isEndAfter = endType == RepeatEndType.AFTER_OCCURRENCES
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { endType = RepeatEndType.AFTER_OCCURRENCES }
                            .padding(vertical = 2.dp)
                            .testTag("repeats_end_after"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isEndAfter,
                            onClick = { endType = RepeatEndType.AFTER_OCCURRENCES }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "After",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (isEndAfter) 1f else 0.7f),
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(42.dp)
                                .alpha(if (isEndAfter) 1f else 0.55f)
                                .clip(RoundedCornerShape(8.dp))
                                .border(
                                    1.dp,
                                    if (isEndAfter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                    RoundedCornerShape(8.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            BasicTextField(
                                value = occurrencesText,
                                onValueChange = { newVal ->
                                    endType = RepeatEndType.AFTER_OCCURRENCES
                                    occurrencesText = newVal.filter { it.isDigit() }.take(3)
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = TextAlign.Center,
                                    fontWeight = FontWeight.Medium
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                                    .testTag("repeats_occurrences_input")
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "occurrences",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (isEndAfter) 1f else 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
        }
    }
}

private fun showDatePicker(
    context: Context,
    initialMillis: Long,
    themeResId: Int,
    onPicked: (Long) -> Unit
) {
    val cal = Calendar.getInstance().apply { timeInMillis = initialMillis }
    DatePickerDialog(
        context,
        themeResId,
        { _, year, month, dayOfMonth ->
            cal.set(Calendar.YEAR, year)
            cal.set(Calendar.MONTH, month)
            cal.set(Calendar.DAY_OF_MONTH, dayOfMonth)
            onPicked(cal.timeInMillis)
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH)
    ).show()
}

fun defaultNextHourMillis(): Long {
    return Calendar.getInstance().apply {
        add(Calendar.HOUR_OF_DAY, 1)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
