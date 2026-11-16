package com.samas.subsplit.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource

/**
 * [stringResource] under a short name: the screens are dense with texts. Inside callbacks
 * (onClick and the like), where composable calls are not allowed, use Context.getString instead.
 *
 * Without arguments the plain overload has to be called: the vararg one runs the text through
 * String.format even with no arguments, and a literal '%' (the Tasker variables hint) then throws.
 */
@Composable
@ReadOnlyComposable
internal fun tr(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) stringResource(id) else stringResource(id, *args)
