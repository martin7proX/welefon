/*
 * wivewa-dialer-android - a dialer application for Android with APIs
 * Copyright (C) 2023 - 2025 Jonas Lochmann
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
package de.wivewa.dialer.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout

@Composable
fun AdaptiveViewSwitcher(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(modifier = modifier, content = content) { measurables, constraints ->
        val usedMeasurable = measurables.firstOrNull {
            (it.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth || !constraints.hasBoundedWidth) &&
                    (it.maxIntrinsicHeight(constraints.maxWidth) <= constraints.maxHeight || !constraints.hasBoundedHeight)
        } ?: measurables.lastOrNull()

        if (usedMeasurable != null) {
            val usedPlacable = usedMeasurable.measure(constraints)

            layout(usedPlacable.measuredWidth, usedPlacable.measuredHeight) {
                usedPlacable.place(0, 0)
            }
        } else {
            layout(constraints.maxWidth, constraints.minHeight) {
                // do nothing
            }
        }
    }
}