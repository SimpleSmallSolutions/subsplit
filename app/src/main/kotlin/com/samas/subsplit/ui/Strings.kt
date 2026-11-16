package com.samas.subsplit.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource

/**
 * [stringResource] under a short name: the screens are dense with texts. Inside callbacks
 * (onClick and the like), where composable calls are not allowed, use Context.getString instead.
 */
@Composable
@ReadOnlyComposable
internal fun tr(@StringRes id: Int, vararg args: Any): String = stringResource(id, *args)
