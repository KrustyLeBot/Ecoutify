"""Tracks and playlists, with the same JSON shape as the Android app (playlists.json)."""
from __future__ import annotations

import re
from dataclasses import dataclass, field, replace
from typing import Any

_VIDEO_ID = re.compile(r"[?&]v=([A-Za-z0-9_-]{11})")

_VIDEO_LINK = re.compile(
    r"(?:youtube\.com/(?:watch/?\?(?:[^\s#]*&)?v=|shorts/|live/|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])",
    re.IGNORECASE,
)


def video_id(url: str) -> str | None:
    match = _VIDEO_ID.search(url)
    return match.group(1) if match else None


def watch_url(vid: str) -> str:
    return f"https://www.youtube.com/watch?v={vid}"


def normalize_url(url: str) -> str:
    """Canonical watch URL, so the same video always has the same URL (YouTube Music links use another host)."""
    vid = video_id(url)
    return watch_url(vid) if vid else url


def find_video_link(text: str) -> str | None:
    """Canonical watch URL of the first YouTube / YouTube Music video link found in text (any link form), or None."""
    match = _VIDEO_LINK.search(text)
    return watch_url(match.group(1)) if match else None


@dataclass(frozen=True)
class Track:
    url: str
    title: str
    artist: str = ""
    duration: int = 0
    thumb: str | None = None

    @property
    def id(self) -> str:
        return video_id(self.url) or self.url

    def to_json(self) -> dict[str, Any]:
        return {"url": self.url, "title": self.title, "artist": self.artist, "duration": self.duration, "thumb": self.thumb}

    @staticmethod
    def from_json(o: dict[str, Any]) -> "Track":
        return Track(
            url=normalize_url(o["url"]),
            title=o["title"],
            artist=o.get("artist") or "",
            duration=int(o.get("duration") or 0),
            thumb=o.get("thumb") or None,
        )


@dataclass(frozen=True)
class Channel:
    """A YouTube channel found by the channel search; subscribers is None when unknown."""
    url: str
    name: str
    subscribers: int | None = None


@dataclass(frozen=True)
class Playlist:
    id: str
    name: str
    tracks: tuple[Track, ...] = field(default_factory=tuple)
    keep_offline: bool = False

    def with_tracks(self, tracks) -> "Playlist":
        return replace(self, tracks=tuple(tracks))

    def to_json(self) -> dict[str, Any]:
        return {"id": self.id, "name": self.name, "keepOffline": self.keep_offline, "tracks": [t.to_json() for t in self.tracks]}

    @staticmethod
    def from_json(o: dict[str, Any]) -> "Playlist":
        return Playlist(
            id=o["id"],
            name=o["name"],
            tracks=tuple(Track.from_json(t) for t in o.get("tracks", [])),
            keep_offline=bool(o.get("keepOffline", False)),
        )


def format_duration(seconds: int) -> str:
    if seconds <= 0:
        return ""
    if seconds >= 3600:
        return f"{seconds // 3600}:{seconds // 60 % 60:02d}:{seconds % 60:02d}"
    return f"{seconds // 60}:{seconds % 60:02d}"


def format_subscribers(count: int | None) -> str:
    """'950 abonnés', '12,3 k abonnés', "1,2 M d'abonnés" (the same wording as on Android)."""
    if count is None:
        return ""

    def short(unit: int) -> str:
        tenths = count // (unit // 10)
        return str(tenths // 10) if tenths >= 1_000 or tenths % 10 == 0 else f"{tenths // 10},{tenths % 10}"

    if count < 1_000:
        return f"{count} abonné{'s' if count > 1 else ''}"
    return f"{short(1_000)} k abonnés" if count < 1_000_000 else f"{short(1_000_000)} M d'abonnés"
