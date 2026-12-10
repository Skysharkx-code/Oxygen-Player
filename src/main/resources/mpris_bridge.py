#!/usr/bin/env python3
"""Oxygen Player: MPRIS-сервис для GNOME.

Панель GNOME (уведомления и календарь) показывает кнопки управления для плееров,
которые зарегистрированы на шине сессии по стандарту MPRIS. Этот скрипт и есть такой плеер.

Протокол с приложением (по одной JSON-строке на сообщение):
  приложение -> скрипт (stdin):  {"status":"Playing","trackId":3,"title":"...","artist":"...",
                                   "lengthUs":123000000,"positionUs":1000000,"art":"/path/cover.jpg",
                                   "canNext":true,"canPrev":true}
  скрипт -> приложение (stdout): {"cmd":"next"} / {"cmd":"seek","positionUs":N} / {"cmd":"seek_rel","offsetUs":N}
"""
import json
import sys
import threading

import gi

gi.require_version("Gio", "2.0")
from gi.repository import Gio, GLib  # noqa: E402

BUS_NAME = "org.mpris.MediaPlayer2.oxygenplayer"
OBJ_PATH = "/org/mpris/MediaPlayer2"
PLAYER_IFACE = "org.mpris.MediaPlayer2.Player"

INTROSPECTION = """
<node>
  <interface name="org.mpris.MediaPlayer2">
    <method name="Raise"/>
    <method name="Quit"/>
    <property name="CanQuit" type="b" access="read"/>
    <property name="CanRaise" type="b" access="read"/>
    <property name="HasTrackList" type="b" access="read"/>
    <property name="Identity" type="s" access="read"/>
    <property name="DesktopEntry" type="s" access="read"/>
    <property name="SupportedUriSchemes" type="as" access="read"/>
    <property name="SupportedMimeTypes" type="as" access="read"/>
  </interface>
  <interface name="org.mpris.MediaPlayer2.Player">
    <method name="Next"/>
    <method name="Previous"/>
    <method name="Pause"/>
    <method name="PlayPause"/>
    <method name="Stop"/>
    <method name="Play"/>
    <method name="Seek">
      <arg direction="in" name="Offset" type="x"/>
    </method>
    <method name="SetPosition">
      <arg direction="in" name="TrackId" type="o"/>
      <arg direction="in" name="Position" type="x"/>
    </method>
    <property name="PlaybackStatus" type="s" access="read"/>
    <property name="Metadata" type="a{sv}" access="read"/>
    <property name="Position" type="x" access="read"/>
    <property name="CanGoNext" type="b" access="read"/>
    <property name="CanGoPrevious" type="b" access="read"/>
    <property name="CanPlay" type="b" access="read"/>
    <property name="CanPause" type="b" access="read"/>
    <property name="CanSeek" type="b" access="read"/>
    <property name="CanControl" type="b" access="read"/>
    <property name="Rate" type="d" access="read"/>
    <property name="MinimumRate" type="d" access="read"/>
    <property name="MaximumRate" type="d" access="read"/>
    <property name="Volume" type="d" access="read"/>
  </interface>
</node>
"""

# Состояние, которое видит GNOME.
state = {
    "status": "Stopped",
    "trackId": 0,
    "title": "",
    "artist": "",
    "lengthUs": 0,
    "positionUs": 0,
    "art": "",
    "canNext": False,
    "canPrev": False,
}

connection = None


def metadata():
    art_uri = ""
    if state["art"]:
        art_uri = Gio.File.new_for_path(state["art"]).get_uri()
    return {
        "mpris:trackid": GLib.Variant("o", "/org/oxygenplayer/track/%d" % state["trackId"]),
        "xesam:title": GLib.Variant("s", state["title"]),
        "xesam:artist": GLib.Variant("as", [state["artist"]]),
        "mpris:length": GLib.Variant("x", state["lengthUs"]),
        "mpris:artUrl": GLib.Variant("s", art_uri),
    }


def property_value(name):
    values = {
        "CanQuit": GLib.Variant("b", False),
        "CanRaise": GLib.Variant("b", False),
        "HasTrackList": GLib.Variant("b", False),
        "Identity": GLib.Variant("s", "Oxygen Player"),
        "DesktopEntry": GLib.Variant("s", "oxygen-player"),
        "SupportedUriSchemes": GLib.Variant("as", []),
        "SupportedMimeTypes": GLib.Variant("as", []),
        "PlaybackStatus": GLib.Variant("s", state["status"]),
        "Metadata": GLib.Variant("a{sv}", metadata()),
        "Position": GLib.Variant("x", state["positionUs"]),
        "CanGoNext": GLib.Variant("b", state["canNext"]),
        "CanGoPrevious": GLib.Variant("b", state["canPrev"]),
        "CanPlay": GLib.Variant("b", True),
        "CanPause": GLib.Variant("b", True),
        "CanSeek": GLib.Variant("b", state["lengthUs"] > 0),
        "CanControl": GLib.Variant("b", True),
        "Rate": GLib.Variant("d", 1.0),
        "MinimumRate": GLib.Variant("d", 1.0),
        "MaximumRate": GLib.Variant("d", 1.0),
        "Volume": GLib.Variant("d", 1.0),
    }
    return values.get(name)


def send(obj):
    sys.stdout.write(json.dumps(obj) + "\n")
    sys.stdout.flush()


def on_method_call(conn, sender, path, iface, method, params, invocation):
    if iface == PLAYER_IFACE:
        if method == "Next":
            send({"cmd": "next"})
        elif method == "Previous":
            send({"cmd": "previous"})
        elif method == "Pause":
            send({"cmd": "pause"})
        elif method == "PlayPause":
            send({"cmd": "playpause"})
        elif method == "Play":
            send({"cmd": "play"})
        elif method == "Stop":
            send({"cmd": "stop"})
        elif method == "Seek":
            send({"cmd": "seek_rel", "offsetUs": params.unpack()[0]})
        elif method == "SetPosition":
            send({"cmd": "seek", "positionUs": params.unpack()[1]})
    invocation.return_value(None)


def on_get_property(conn, sender, path, iface, name):
    return property_value(name)


def emit_changed(props):
    if connection is None or not props:
        return
    connection.emit_signal(
        None,
        OBJ_PATH,
        "org.freedesktop.DBus.Properties",
        "PropertiesChanged",
        GLib.Variant("(sa{sv}as)", (PLAYER_IFACE, props, [])),
    )


def apply_state(new):
    """Вызывается в главном цикле GLib: обновляет состояние и сообщает GNOME об изменениях."""
    changed = {}
    if new["status"] != state["status"]:
        state["status"] = new["status"]
        changed["PlaybackStatus"] = GLib.Variant("s", state["status"])
    track_changed = (
        new["trackId"] != state["trackId"]
        or new["title"] != state["title"]
        or new["artist"] != state["artist"]
        or new["lengthUs"] != state["lengthUs"]
        or new["art"] != state["art"]
    )
    state.update(new)
    state["positionUs"] = new["positionUs"]
    if track_changed:
        changed["Metadata"] = GLib.Variant("a{sv}", metadata())
    changed["CanGoNext"] = GLib.Variant("b", state["canNext"])
    changed["CanGoPrevious"] = GLib.Variant("b", state["canPrev"])
    emit_changed(changed)
    return False


def read_stdin():
    """Чтение состояния от приложения в отдельном потоке."""
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            msg = json.loads(line)
        except ValueError:
            continue
        GLib.idle_add(apply_state, msg)
    GLib.idle_add(loop.quit)


def on_bus_acquired(conn, name):
    global connection
    connection = conn
    node = Gio.DBusNodeInfo.new_for_xml(INTROSPECTION)
    for iface in node.interfaces:
        conn.register_object(OBJ_PATH, iface, on_method_call, on_get_property, None)


def on_name_lost(conn, name):
    # Имя занято или потеряно: продолжать бессмысленно.
    loop.quit()


loop = GLib.MainLoop()

if __name__ == "__main__":
    Gio.bus_own_name(
        Gio.BusType.SESSION,
        BUS_NAME,
        Gio.BusNameOwnerFlags.NONE,
        on_bus_acquired,
        None,
        on_name_lost,
    )
    threading.Thread(target=read_stdin, daemon=True).start()
    loop.run()
