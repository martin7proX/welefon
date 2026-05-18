/*
 * wivewa-dialer-android - a dialer application for Android with APIs
 * Copyright (C) 2023 - 2026 Jonas Lochmann
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see https://www.gnu.org/licenses/.
 */
package de.wivewa.dialer.ui.calllog

import android.telecom.PhoneAccountHandle
import de.wivewa.dialer.R
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import de.wivewa.dialer.ui.AdaptiveViewSwitcher
import de.wivewa.dialer.ui.padding.PaddingValueSum

@Composable
fun CallLogList(
    list: LazyPagingItems<ComposableCallLogItem>,
    expandedCall: ExpandedCall?,
    updateExpandedCall: (ExpandedCall?) -> Unit,
    actions: CallLogItemActions,
    now: Long,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues()
) {
    LazyColumn (
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValueSum(contentPadding, PaddingValues(8.dp)),
        modifier = modifier
    ) {
        items(
            count = list.itemCount,
            key = list.itemKey { it.id }
        ) { index ->
            val item = list[index]

            val expandState =
                if (expandedCall == null || item == null || item.id != expandedCall.id) CallExpandState.None
                else if (expandedCall.more) CallExpandState.Full
                else CallExpandState.Basic

            CallLogListItem(
                item = item,
                now = now,
                expandState = expandState,
                onUpdateExpanded = { expand -> when (expand) {
                    CallExpandState.None -> updateExpandedCall(null)
                    CallExpandState.Basic -> item?.id?.also { updateExpandedCall(ExpandedCall(it, false)) }
                    CallExpandState.Full -> item?.id?.also { updateExpandedCall(ExpandedCall(it, true)) }
                } },
                actions = actions
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LazyItemScope.CallLogListItem(
    item: ComposableCallLogItem?,
    now: Long,
    expandState: CallExpandState,
    onUpdateExpanded: (CallExpandState) -> Unit,
    actions: CallLogItemActions
) {
    val placeholderColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f)

    Card (
        modifier = Modifier
            .combinedClickable(
                enabled = item != null,
                onClick = {
                    onUpdateExpanded(
                        if (expandState == CallExpandState.None) CallExpandState.Basic
                        else CallExpandState.None
                    )
                },
                onLongClick = if (expandState != CallExpandState.Full) ({
                    onUpdateExpanded(CallExpandState.Full)
                }) else null
            )
            .fillMaxWidth()
            .animateItem()
    ) {
        Column (
            modifier = Modifier.padding(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1.0f)
                ) {
                    if (item == null) {
                        Text(
                            "123456789",
                            color = placeholderColor,
                            modifier = Modifier.background(placeholderColor),
                            style = MaterialTheme.typography.titleLarge,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1
                        )
                    } else {
                        val number = item.first.number.ifEmpty { stringResource(R.string.call_unknown_caller) }

                        Crossfade(expandState != CallExpandState.None) { isExpanded ->
                            Row {
                                Text(
                                    item.first.contactName ?: number,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1.0f, false).then(
                                        if (!isExpanded) Modifier else Modifier.basicMarquee()
                                    ),
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (item.isMulti && !isExpanded) {
                                    Spacer(Modifier.width(8.dp))

                                    Text(
                                        "(${item.items.size})",
                                        fontStyle = FontStyle.Italic,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                            }
                        }

                        if (item.first.contactName != null) Text(number)
                    }

                    if (item == null) {
                        Text(
                            "a few minutes ago - 12 minutes",
                            color = placeholderColor,
                            modifier = Modifier.background(placeholderColor)
                        )
                    } else {
                        Row {
                            Crossfade(
                                targetState = expandState != CallExpandState.None,
                                modifier = Modifier.weight(1.0f),
                            ) { isExpanded ->
                                val startTime =
                                    if (isExpanded) listOf(
                                        formatAbsoluteTime(item.first.time, true),
                                        formatAbsoluteTime(item.first.time, false)
                                    )
                                    else listOf(formatRelativeTime(item.first.time, now = now).toString())

                                AdaptiveViewSwitcher {
                                    startTime.forEach {
                                        Text(
                                            it,
                                            overflow = TextOverflow.Ellipsis,
                                            maxLines = 1,
                                            modifier = if (isExpanded) Modifier.basicMarquee() else Modifier
                                        )
                                    }
                                }
                            }

                            val duration =
                                if (item.first.duration > 0) DateUtils.formatElapsedTime(item.first.duration)
                                else null

                            if (duration != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(duration, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(16.dp))
                            }
                        }
                    }
                }

                item?.first?.type?.let {
                    TypeView(
                        it,
                        item.first.phoneAccountColor,
                        Modifier
                            .size(48.dp)
                            .padding(end = 8.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expandState != CallExpandState.None) {
                Column(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (historyItem in item?.items?.let { it.subList(1, it.size) } ?: emptyList()) {
                        Row (
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AdaptiveViewSwitcher(Modifier.weight(1.0f)) {
                                listOf(
                                    formatAbsoluteTime(historyItem.time, true),
                                    formatAbsoluteTime(historyItem.time, false)
                                ).forEach {
                                    Text(
                                        it,
                                        modifier = Modifier.basicMarquee(),
                                    )
                                }
                            }

                            Spacer(Modifier.width(8.dp))

                            val duration =
                                if (historyItem.duration > 0) DateUtils.formatElapsedTime(historyItem.duration)
                                else null

                            if (duration != null) {
                                Text(duration, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                            }

                            historyItem.type?.let {
                                TypeView(
                                    it,
                                    historyItem.phoneAccountColor,
                                    Modifier
                                        .padding(start = 16.dp, end = 16.dp)
                                        .size(24.dp)
                                )
                            }
                        }
                    }

                    if (item != null) {
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AnimatedVisibility(visible = expandState == CallExpandState.Full) {
                                IconButton(onClick = {
                                    actions.removeItem(item.items.map { it.id })
                                }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        stringResource(R.string.call_log_action_delete)
                                    )
                                }
                            }

                            IconButton(onClick = { actions.editNumber(item.first.number) }) {
                                Icon(
                                    Icons.Default.Edit,
                                    stringResource(R.string.call_log_action_edit)
                                )
                            }

                            IconButton(onClick = { actions.copyNumberToClipboard(item.first.number) }) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    stringResource(R.string.call_log_action_clipboard)
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Button(onClick = {
                                actions.dialNumber(
                                    item.first.number,
                                    item.first.phoneAccountHandle
                                )
                            }) {
                                Text(stringResource(R.string.call_log_action_call))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeView(
    type: CallLogItem.Type,
    phoneAccountColor: Int?,
    modifier: Modifier
) {
    val tint =
        if (phoneAccountColor == null || phoneAccountColor == 0) LocalContentColor.current
        else Color(phoneAccountColor).copy(alpha = 1f)

    Icon(
        when (type) {
            CallLogItem.Type.Incoming -> Icons.Default.CallReceived
            CallLogItem.Type.Missed -> Icons.Default.CallMissed
            CallLogItem.Type.Outgoing -> Icons.Default.CallMade
            CallLogItem.Type.Mailbox -> Icons.Default.Voicemail
            CallLogItem.Type.Blocked -> Icons.Default.Block
            CallLogItem.Type.ExternallyAnswered -> Icons.Default.PhoneForwarded
            CallLogItem.Type.Rejected -> Icons.Default.CallEnd
        },
        contentDescription = when (type) {
            CallLogItem.Type.Incoming -> stringResource(R.string.call_log_type_incoming)
            CallLogItem.Type.Missed -> stringResource(R.string.call_log_type_missed)
            CallLogItem.Type.Outgoing -> stringResource(R.string.call_log_type_outgoing)
            CallLogItem.Type.Mailbox -> stringResource(R.string.call_log_type_mailbox)
            CallLogItem.Type.Blocked -> stringResource(R.string.call_log_type_block)
            CallLogItem.Type.ExternallyAnswered -> stringResource(R.string.call_log_type_externally_answered)
            CallLogItem.Type.Rejected -> stringResource(R.string.call_log_type_rejected)
        },
        modifier = modifier,
        tint = tint
    )
}

private fun formatRelativeTime(time: Long, now: Long) =
    DateUtils.getRelativeTimeSpanString(
        time,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_SHOW_DATE
    )

@Composable
private fun formatAbsoluteTime(time: Long, long: Boolean) =
    DateUtils.formatDateTime(
        LocalContext.current,
        time,
        DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_TIME or
                DateUtils.FORMAT_SHOW_WEEKDAY or
                DateUtils.FORMAT_ABBREV_WEEKDAY or
                (if (long) 0 else DateUtils.FORMAT_NUMERIC_DATE)
    )

class CallLogItemActions(
    val copyNumberToClipboard: (String) -> Unit,
    val dialNumber: (String, PhoneAccountHandle?) -> Unit,
    val editNumber: (String) -> Unit,
    val removeItem: (List<Long>) -> Unit
)