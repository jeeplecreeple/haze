package haze.ui.screens

import androidx.compose.runtime.Composable
import haze.app.Session
import haze.model.Album
import haze.model.Artist
import haze.model.Playlist
import haze.ui.SettingsSection
import haze.ui.UiState

@Composable fun LibraryScreen(ui: UiState) {}
@Composable fun DjScreen(ui: UiState) {}
@Composable fun SettingsScreen(ui: UiState, section: SettingsSection?) {}
@Composable fun SetupFlow() {}
@Composable fun Splash() {}
@Composable fun TrackMenuSheet(ui: UiState) {}
@Composable fun WelcomeScreen(session: Session) {}
