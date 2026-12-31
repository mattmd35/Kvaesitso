package de.mm20.launcher2.ui.launcher.searchbar

import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import de.mm20.launcher2.nightscreen.NightScreen
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import de.mm20.launcher2.ui.launcher.search.apps.drawer.AppDrawerVM
import de.mm20.launcher2.ui.launcher.sheets.LocalBottomSheetManager
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.settings.SettingsActivity

@Composable
fun RowScope.SearchBarMenu(
    searchBarValue: String,
    onInputClear: () -> Unit,
) {
    val context = LocalContext.current
    var showOverflowMenu by remember { mutableStateOf(false) }
    val rightIcon = AnimatedImageVector.animatedVectorResource(R.drawable.anim_ic_menu_clear)

    Box(contentAlignment = Alignment.TopEnd) {
        IconButton(
            onClick = {
                if (searchBarValue.isNotBlank()) onInputClear()
                else showOverflowMenu = true
            },
        ) {
            Icon(
                painter = rememberAnimatedVectorPainter(
                    rightIcon,
                    atEnd = searchBarValue.isNotEmpty()
                ),
                contentDescription = stringResource(if (searchBarValue.isNotBlank()) R.string.action_clear else R.string.action_more_actions),
                tint = LocalContentColor.current
            )
        }
        DropdownMenuPopup(
            expanded = showOverflowMenu,
            onDismissRequest = { showOverflowMenu = false },
        ) {
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShapes(),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .align(Alignment.Start)
            ) {
                DropdownMenuItem(
                    shape = MenuDefaults.leadingItemShape,
                    onClick = {
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SET_WALLPAPER),
                                null
                            )
                        )
                        showOverflowMenu = false
                    },
                    text = {
                        Text(stringResource(R.string.wallpaper))
                    },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.wallpaper_24px), contentDescription = null)
                    }
                )
                val sheetManager = LocalBottomSheetManager.current
                DropdownMenuItem(
                    shape = MenuDefaults.middleItemShape,
                    onClick = {
                        sheetManager.showEditFavoritesSheet()
                        showOverflowMenu = false
                    },
                    text = {
                        Text(stringResource(R.string.menu_item_edit_favs))
                    },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.edit_24px), contentDescription = null)
                    }
                )
                val drawerVM: AppDrawerVM = viewModel()
                val canRearrange by drawerVM.canEdit
                val isRearranging by drawerVM.isEditing
                if (canRearrange && !isRearranging) {
                    DropdownMenuItem(
                        shape = MenuDefaults.middleItemShape,
                        onClick = {
                            drawerVM.startEditing()
                            showOverflowMenu = false
                        },
                        text = {
                            Text(stringResource(R.string.app_drawer_rearrange))
                        },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.drag_indicator_24px), contentDescription = null)
                        }
                    )
                }
                val nightScreen: NightScreen = koinInject()
                val nightScreenActive by nightScreen.isActive.collectAsState()
                val menuScope = rememberCoroutineScope()
                DropdownMenuItem(
                    shape = MenuDefaults.middleItemShape,
                    onClick = {
                        if (!nightScreen.canDrawOverlays()) {
                            context.startActivity(
                                Intent(context, SettingsActivity::class.java)
                                    .putExtra(SettingsActivity.EXTRA_ROUTE, SettingsActivity.ROUTE_NIGHT_SCREEN)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            )
                        } else {
                            menuScope.launch { nightScreen.toggle() }
                        }
                        showOverflowMenu = false
                    },
                    text = {
                        Text(
                            stringResource(
                                if (nightScreenActive) R.string.night_screen_turn_off
                                else R.string.night_screen_turn_on
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(
                            painterResource(if (nightScreenActive) R.drawable.dark_mode_24px_filled else R.drawable.dark_mode_24px),
                            contentDescription = null
                        )
                    }
                )
                DropdownMenuItem(
                    shape = MenuDefaults.middleItemShape,
                    onClick = {
                        context.startActivity(
                            Intent(context, SettingsActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        showOverflowMenu = false
                    },
                    text = {
                        Text(stringResource(R.string.settings))
                    },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.settings_24px), contentDescription = null)
                    }
                )
                val colorScheme = MaterialTheme.colorScheme
                DropdownMenuItem(
                    shape = MenuDefaults.trailingItemShape,
                    onClick = {
                        CustomTabsIntent.Builder()
                            .setDefaultColorSchemeParams(
                                CustomTabColorSchemeParams.Builder()
                                    .setToolbarColor(colorScheme.primaryContainer.toArgb())
                                    .setSecondaryToolbarColor(colorScheme.secondaryContainer.toArgb())
                                    .build()
                            )
                            .build()
                            .launchUrl(
                                context,
                                Uri.parse("https://kvaesitso.mm20.de/docs/user-guide")
                            )
                        showOverflowMenu = false
                    },
                    text = {
                        Text(stringResource(R.string.help))
                    },
                    leadingIcon = {
                        Icon(painterResource(R.drawable.help_24px), contentDescription = null)
                    }
                )
            }
        }
    }
}