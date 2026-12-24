"""The three screens: For you, Search, Library."""
from __future__ import annotations

import random

from PySide6.QtCore import Qt
from PySide6.QtWidgets import (QCheckBox, QHBoxLayout, QInputDialog, QLabel, QLineEdit, QListWidget, QListWidgetItem,
                               QMessageBox, QPushButton, QSplitter, QTabWidget, QVBoxLayout, QWidget)

from ..core.models import Channel, Playlist, find_video_link, format_subscribers
from ..core.recommender import recommend
from ..services.async_util import run_async
from .track_table import TrackTable


def _header(title: str, subtitle: str = "") -> tuple[QHBoxLayout, QLabel, QLabel]:
    row = QHBoxLayout()
    column = QVBoxLayout()
    title_label = QLabel(title)
    title_label.setObjectName("title")
    sub = QLabel(subtitle)
    sub.setObjectName("dim")
    column.addWidget(title_label)
    column.addWidget(sub)
    row.addLayout(column, 1)
    return row, title_label, sub


class ForYouPage(QWidget):
    def __init__(self, ctx):
        super().__init__()
        self.ctx = ctx
        self.loading = False
        row, _, self.subtitle = _header("Pour toi", "D'après tes titres téléchargés et tes playlists")
        self.refresh_button = QPushButton("Actualiser")
        self.refresh_button.clicked.connect(self.refresh)
        row.addWidget(self.refresh_button)
        self.table = TrackTable(ctx)
        self.table.play_requested.connect(ctx.player.play_queue)
        layout = QVBoxLayout(self)
        layout.addLayout(row)
        layout.addWidget(self.table)
        self.table.set_tracks(ctx.local_state.recommendations())  # the last ones, available offline
        ctx.library_changed.connect(self.table.refresh_state)

    def refresh(self) -> None:
        if self.loading or not self.ctx.online():
            return
        self.loading = True
        self.subtitle.setText("Recherche de suggestions…")

        def done(result) -> None:
            self.loading = False
            self.subtitle.setText("D'après tes titres téléchargés et tes playlists")
            if isinstance(result, Exception):
                self.ctx.message.emit(f"Suggestions impossibles : {result}")
            elif result:
                self.table.set_tracks(result)
                self.ctx.local_state.save_recommendations(result)

        run_async(lambda: recommend(self.ctx.catalog, self.ctx.store), done, done)


class SearchPage(QWidget):
    """Two searches: songs of YouTube Music, or any YouTube channel and its videos (newest first)."""

    def __init__(self, ctx):
        super().__init__()
        self.ctx = ctx
        row, _, _ = _header("Recherche")
        self.input = QLineEdit()
        self.input.returnPressed.connect(self.search)
        self.table = TrackTable(ctx)
        self.table.play_requested.connect(ctx.player.play_queue)
        self.modes = QTabWidget()
        self.modes.setDocumentMode(True)
        self.modes.tabBar().setDrawBase(False)
        self.modes.addTab(self.table, "Musique")
        self.modes.addTab(self._channels_tab(), "Chaînes")
        self.modes.currentChanged.connect(self._mode_changed)
        layout = QVBoxLayout(self)
        layout.addLayout(row)
        layout.addWidget(self.input)
        layout.addWidget(self.modes)
        ctx.library_changed.connect(self.table.refresh_state)
        ctx.library_changed.connect(self.videos.refresh_state)
        self._searched = ["", ""]  # what each tab currently shows
        self.channel: Channel | None = None
        self._next: int | None = None
        self._loading = False
        self._mode_changed()

    def _channels_tab(self) -> QWidget:
        self.channels = QListWidget()
        self.channels.setObjectName("playlists")
        self.channels.currentItemChanged.connect(self._channel_selected)
        self.videos_title = QLabel("Cherche une chaîne, puis choisis-la pour voir ses vidéos")
        self.videos_title.setObjectName("dim")
        self.videos = TrackTable(self.ctx)
        self.videos.play_requested.connect(self.ctx.player.play_queue)
        self.more = QPushButton("Vidéos plus anciennes")
        self.more.clicked.connect(self._load_videos)
        self.more.hide()
        right = QWidget()
        column = QVBoxLayout(right)
        column.addWidget(self.videos_title)
        column.addWidget(self.videos)
        column.addWidget(self.more)
        splitter = QSplitter()
        splitter.addWidget(self.channels)
        splitter.addWidget(right)
        splitter.setStretchFactor(1, 1)
        splitter.setSizes([280, 900])
        return splitter

    def _mode_changed(self, _index: int = 0) -> None:
        """What is typed is searched in the other tab too when it was not yet."""
        mode = self.modes.currentIndex()
        self.input.setPlaceholderText("Nom d'une chaîne YouTube" if mode else "Titre, artiste ou lien YouTube")
        query = self.input.text().strip()
        if query and query != self._searched[mode] and self.ctx.online():
            self.search()

    def search(self) -> None:
        query = self.input.text().strip()
        if not query:
            return
        if not self.ctx.online():
            self.ctx.message.emit("La recherche nécessite une connexion")
            return
        if find_video_link(query) and self.modes.currentIndex():
            self.modes.setCurrentIndex(0)  # a link gives that one video; changing tab runs the search
            return
        mode = self.modes.currentIndex()
        self._searched[mode] = query

        def done(result) -> None:
            if self._searched[mode] != query:
                return  # a newer search has taken over
            if isinstance(result, Exception):
                self._searched[mode] = ""
                self.ctx.message.emit(f"Recherche impossible : {result}")
                return
            if mode:
                self._show_channels(result)
            else:
                self.table.set_tracks(result)
            if not result:
                self.ctx.message.emit("Aucune chaîne trouvée" if mode else "Aucun résultat")

        search = self.ctx.catalog.search_channels if mode else self.ctx.catalog.search
        run_async(lambda: search(query), done, done)

    # --- channels ---
    def _show_channels(self, channels) -> None:
        self.channels.clear()
        self._open(None)
        for channel in channels:
            item = QListWidgetItem("\n".join(filter(None, [channel.name, format_subscribers(channel.subscribers)])))
            item.setData(Qt.ItemDataRole.UserRole, channel)
            self.channels.addItem(item)

    def _channel_selected(self, item: QListWidgetItem | None, _previous=None) -> None:
        if item is not None:
            self._open(item.data(Qt.ItemDataRole.UserRole))

    def _open(self, channel: Channel | None) -> None:
        self.channel, self._next, self._loading = channel, 1, False
        self.videos.set_tracks([])
        self.more.hide()
        self.videos_title.setText("" if channel is None else channel.name)
        if channel is not None:
            self._load_videos()

    def _load_videos(self) -> None:
        channel, start = self.channel, self._next
        if channel is None or start is None or self._loading:
            return
        self._loading = True
        self.more.setEnabled(False)
        self.videos_title.setText(f"{channel.name} : chargement des vidéos…")

        def done(result) -> None:
            if self.channel is not channel:
                return  # another channel was opened meanwhile
            self._loading = False
            self.more.setEnabled(True)
            if isinstance(result, Exception):
                self.videos_title.setText(channel.name)
                self.more.show()  # to try again
                self.ctx.message.emit(f"Vidéos indisponibles : {result}")
                return
            tracks, self._next = result
            self.videos.set_tracks(dict.fromkeys(self.videos.tracks + tracks))
            self.more.setVisible(self._next is not None)
            self.videos_title.setText(f"{channel.name} : les plus récentes d'abord" if self.videos.tracks else f"{channel.name} : aucune vidéo")

        run_async(lambda: self.ctx.catalog.channel_videos(channel, start), done, done)


class LibraryPage(QWidget):
    def __init__(self, ctx):
        super().__init__()
        self.ctx = ctx
        self.selected_id: str | None = None

        self.playlists = QListWidget()
        self.playlists.setObjectName("playlists")
        self.playlists.currentItemChanged.connect(self._selected)
        new = QPushButton("Nouvelle playlist")
        new.clicked.connect(self._new)
        import_button = QPushButton("Importer…")
        import_button.clicked.connect(self._import)
        buttons = QHBoxLayout()
        buttons.addWidget(new)
        buttons.addWidget(import_button)
        left = QWidget()
        left_layout = QVBoxLayout(left)
        left_layout.addWidget(self.playlists)
        left_layout.addLayout(buttons)

        row, self.name, self.info = _header("Bibliothèque", "Crée une playlist, ajoute-y des titres, puis télécharge-les")
        self.play = QPushButton("Lecture")
        self.play.setObjectName("primary")
        self.play.clicked.connect(self._play)
        self.rename = QPushButton("Renommer")
        self.rename.clicked.connect(self._rename)
        self.delete = QPushButton("Supprimer")
        self.delete.clicked.connect(self._delete)
        self.download_all = QPushButton("Tout télécharger")
        self.download_all.clicked.connect(self._download_all)
        self.keep = QCheckBox("Garder hors ligne (téléchargement automatique)")
        self.keep.clicked.connect(self._keep)
        for button in (self.play, self.rename, self.delete, self.download_all):
            row.addWidget(button)
        self.table = TrackTable(ctx)
        self.table.play_requested.connect(ctx.player.play_queue)
        right = QWidget()
        right_layout = QVBoxLayout(right)
        right_layout.addLayout(row)
        right_layout.addWidget(self.keep)
        right_layout.addWidget(self.table)

        splitter = QSplitter()
        splitter.addWidget(left)
        splitter.addWidget(right)
        splitter.setStretchFactor(1, 1)
        splitter.setSizes([260, 900])
        layout = QVBoxLayout(self)
        layout.addWidget(splitter)

        ctx.library_changed.connect(self.reload)
        self.reload()

    # --- data ---
    def current(self) -> Playlist | None:
        return next((p for p in self.ctx.store.playlists() if p.id == self.selected_id), None)

    def reload(self) -> None:
        """Rebuilds the playlist list and the open playlist from the folder."""
        playlists = self.ctx.store.playlists()
        self.playlists.blockSignals(True)
        self.playlists.clear()
        for playlist in playlists:
            offline = sum(1 for t in playlist.tracks if self.ctx.store.is_downloaded(t.url))
            item = QListWidgetItem(f"{playlist.name}\n{offline}/{len(playlist.tracks)} hors ligne")
            item.setData(Qt.ItemDataRole.UserRole, playlist.id)
            self.playlists.addItem(item)
            if playlist.id == self.selected_id:
                self.playlists.setCurrentItem(item)
        self.playlists.blockSignals(False)
        if self.current() is None and playlists:
            self.selected_id = playlists[0].id
            self.playlists.setCurrentRow(0)
        self._show(self.current())

    def _show(self, playlist: Playlist | None) -> None:
        for widget in (self.play, self.rename, self.delete, self.download_all, self.keep):
            widget.setEnabled(playlist is not None)
        if playlist is None:
            self.name.setText("Bibliothèque")
            self.info.setText("Crée une playlist, ajoute-y des titres, puis télécharge-les")
            self.table.set_tracks([])
            return
        offline = sum(1 for t in playlist.tracks if self.ctx.store.is_downloaded(t.url))
        self.name.setText(playlist.name)
        self.info.setText(f"{offline}/{len(playlist.tracks)} hors ligne")
        self.keep.setChecked(playlist.keep_offline)
        # keep the table (and the selection) when nothing changed in the list itself
        if [t for t in self.table.tracks] != list(playlist.tracks) or self.table.playlist is None or self.table.playlist.id != playlist.id:
            self.table.set_tracks(playlist.tracks, playlist)
        else:
            self.table.playlist = playlist
            self.table.refresh_state()

    def _selected(self, item: QListWidgetItem | None, _previous=None) -> None:
        self.selected_id = item.data(Qt.ItemDataRole.UserRole) if item else None
        self._show(self.current())

    # --- actions ---
    def _new(self) -> None:
        name, ok = QInputDialog.getText(self, "Nouvelle playlist", "Nom :")
        if ok and name.strip():
            created = self.ctx.create_playlist(name)
            if created is not None:
                self.selected_id = created.id
            self.reload()

    def _import(self) -> None:
        link, ok = QInputDialog.getText(self, "Importer une playlist", "Lien d'une playlist YouTube ou YouTube Music :")
        if ok and "list=" in link:
            self.ctx.import_playlist(link)

    def _play(self) -> None:
        playlist = self.current()
        if playlist and playlist.tracks:
            self.ctx.player.play_shuffled(playlist.tracks)

    def _rename(self) -> None:
        playlist = self.current()
        if playlist:
            name, ok = QInputDialog.getText(self, "Renommer la playlist", "Nom :", text=playlist.name)
            if ok and name.strip():
                self.ctx.rename_playlist(playlist, name)

    def _delete(self) -> None:
        playlist = self.current()
        if playlist and QMessageBox.question(self, "Supprimer", f"Supprimer « {playlist.name} » ?\nLes titres téléchargés qui ne sont dans aucune autre playlist seront supprimés.") == QMessageBox.StandardButton.Yes:
            self.selected_id = None
            self.ctx.delete_playlist(playlist)

    def _download_all(self) -> None:
        playlist = self.current()
        if playlist:
            self.ctx.download(playlist.tracks)

    def _keep(self, checked: bool) -> None:
        playlist = self.current()
        if playlist:
            self.ctx.set_keep_offline(playlist, checked)
