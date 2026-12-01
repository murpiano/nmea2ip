#!/usr/bin/env python3
"""NMEA2IP PC receiver: terminal listener or Windows tray application."""

import argparse
import socket
import sys
import threading
from datetime import date
from pathlib import Path


APP_NAME = "NMEA2IP"
APP_AUTHOR = f"© {date.today().year} murpiano"
DEFAULT_PROTOCOL = "udp"
DEFAULT_PORT = 10110


def run_udp(port: int) -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.bind(("0.0.0.0", port))
    print(f"UDP: слушаю порт {port}")
    while True:
        data, addr = sock.recvfrom(4096)
        for line in data.decode(errors="replace").splitlines():
            if line:
                print(f"[{addr[0]}] {line}")


def run_tcp(port: int) -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("0.0.0.0", port))
    sock.listen(1)
    print(f"TCP: слушаю порт {port}, жду подключение телефона...")
    while True:
        conn, addr = sock.accept()
        print(f"Подключился {addr[0]}")
        with conn:
            data = b""
            while True:
                chunk = conn.recv(4096)
                if not chunk:
                    break
                data += chunk
                while b"\n" in data:
                    line, data = data.split(b"\n", 1)
                    line = line.decode(errors="replace").strip()
                    if line:
                        print(f"[{addr[0]}] {line}")
        print(f"Отключился {addr[0]}")


class NmeaReceiver:
    """Stoppable UDP/TCP receiver used by the tray interface."""

    def __init__(self, status_callback):
        self.status_callback = status_callback
        self.protocol = DEFAULT_PROTOCOL
        self.port = DEFAULT_PORT
        self.running = False
        self._stop = threading.Event()
        self._socket = None
        self._thread = None

    def start(self, protocol: str, port: int) -> None:
        self.stop()
        self.protocol, self.port = protocol, port
        self._stop.clear()
        if protocol == "udp":
            self._socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            self._socket.bind(("0.0.0.0", port))
        else:
            self._socket = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            self._socket.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            self._socket.bind(("0.0.0.0", port))
            self._socket.listen(4)
        self._socket.settimeout(0.25)
        self.running = True
        self._thread = threading.Thread(target=self._receive, daemon=True)
        self._thread.start()
        self.status_callback(f"Приём: {protocol.upper()} · порт {port}")

    def stop(self) -> None:
        self._stop.set()
        self.running = False
        if self._socket is not None:
            try:
                self._socket.close()
            except OSError:
                pass
            self._socket = None
        if self._thread is not None and self._thread is not threading.current_thread():
            self._thread.join(timeout=1)
        self._thread = None

    def _receive(self) -> None:
        while not self._stop.is_set():
            try:
                if self.protocol == "udp":
                    data, address = self._socket.recvfrom(4096)
                    self._print_lines(data, address[0])
                else:
                    connection, address = self._socket.accept()
                    self.status_callback(f"Подключено: {address[0]} · TCP {self.port}")
                    with connection:
                        connection.settimeout(0.25)
                        while not self._stop.is_set():
                            try:
                                data = connection.recv(4096)
                            except socket.timeout:
                                continue
                            if not data:
                                break
                            self._print_lines(data, address[0])
                    if not self._stop.is_set():
                        self.status_callback(f"Приём: TCP · порт {self.port}")
            except socket.timeout:
                continue
            except OSError:
                break

    @staticmethod
    def _print_lines(data: bytes, host: str) -> None:
        for line in data.decode(errors="replace").splitlines():
            if line:
                print(f"[{host}] {line}")


class TrayReceiverApp:
    COLORS = {
        "ink": "#07182D", "surface": "#0D2745", "surface_alt": "#123555",
        "line": "#285879", "accent": "#59C9FF", "accent_active": "#9BE4FF",
        "text": "#EAF5FF", "muted": "#A7BED0", "success": "#4BE0A1", "danger": "#FF9A9A",
    }

    def __init__(self, protocol: str, port: int) -> None:
        try:
            import tkinter as tk
            from tkinter import ttk
            import pystray
            from PIL import Image, ImageDraw
        except ImportError as exc:
            raise RuntimeError("Для режима трея: python -m pip install -r pc/requirements.txt") from exc
        self.tk, self.ttk, self.pystray, self.Image, self.ImageDraw = tk, ttk, pystray, Image, ImageDraw
        self.root = tk.Tk()
        self.root.withdraw()
        self.protocol = tk.StringVar(value=protocol.upper())
        self.port = tk.StringVar(value=str(port))
        self.status = "Приём остановлен"
        self.status_value = tk.StringVar(value=self.status)
        self.receiver = NmeaReceiver(self.set_status)
        self.window = None
        self.icon = pystray.Icon("nmea2ip", self._tray_image(), APP_NAME, self._menu())

    def _tray_image(self):
        logo = Path(__file__).resolve().parents[1] / "resources" / "logo.png"
        try:
            return self.Image.open(logo).convert("RGBA").resize((64, 64))
        except OSError:
            image = self.Image.new("RGBA", (64, 64), self.COLORS["ink"])
            self.ImageDraw.Draw(image).ellipse((10, 10, 54, 54), fill=self.COLORS["accent"])
            return image

    def _menu(self):
        item = self.pystray.MenuItem
        return self.pystray.Menu(
            item(lambda _: self.status, None, enabled=False), self.pystray.Menu.SEPARATOR,
            item("Настройки…", self.open_settings, default=True),
            item(lambda _: "Остановить приём" if self.receiver.running else "Запустить приём", self.toggle),
            self.pystray.Menu.SEPARATOR, item("Выход", self.quit),
        )

    def run(self) -> None:
        self.icon.run_detached()
        self.show_settings()
        self.root.mainloop()

    def open_settings(self, icon=None, item=None) -> None:
        self.root.after(0, self.show_settings)

    def show_settings(self) -> None:
        if self.window is None or not self.window.winfo_exists():
            self._make_window()
        self.window.deiconify()
        self.window.lift()
        self.window.focus_force()
        self.protocol_box.focus_set()

    def _make_window(self) -> None:
        tk, ttk, c = self.tk, self.ttk, self.COLORS
        self.window = tk.Toplevel(self.root)
        self.window.title(f"{APP_NAME} — настройки")
        self.window.geometry("560x430")
        self.window.minsize(500, 390)
        self.window.configure(bg=c["ink"])
        self.window.protocol("WM_DELETE_WINDOW", self.hide_settings)
        self.window.bind("<Escape>", lambda _: self.hide_settings())
        style = ttk.Style(self.window)
        style.theme_use("clam")
        style.configure("Nmea.TCombobox", fieldbackground=c["surface_alt"], background=c["surface_alt"], foreground=c["text"], arrowcolor=c["accent"], padding=8)
        header = tk.Frame(self.window, bg=c["surface"], padx=28, pady=22)
        header.pack(fill="x")
        tk.Label(header, text="NMEA / IP", font=("Segoe UI Semibold", 19), bg=c["surface"], fg=c["text"]).pack(anchor="w")
        tk.Label(header, text="Приём навигационных данных на этом компьютере", bg=c["surface"], fg=c["muted"]).pack(anchor="w", pady=(4, 0))
        body = tk.Frame(self.window, bg=c["ink"], padx=28, pady=22)
        body.pack(fill="both", expand=True)
        form = tk.Frame(body, bg=c["ink"])
        form.pack(fill="x")
        form.columnconfigure((0, 1), weight=1)
        for column, title in enumerate(("Протокол", "Порт")):
            tk.Label(form, text=title, bg=c["ink"], fg=c["muted"], font=("Segoe UI Semibold", 9)).grid(row=0, column=column, sticky="w", padx=(0, 8) if column == 0 else (8, 0), pady=(0, 7))
        self.protocol_box = ttk.Combobox(form, textvariable=self.protocol, values=("UDP", "TCP"), state="readonly", style="Nmea.TCombobox")
        self.protocol_box.grid(row=1, column=0, sticky="ew", padx=(0, 8))
        self.port_entry = tk.Entry(form, textvariable=self.port, bg=c["surface_alt"], fg=c["text"], insertbackground=c["text"], relief="flat", highlightthickness=1, highlightbackground=c["line"], highlightcolor=c["accent"], font=("Cascadia Mono", 11))
        self.port_entry.grid(row=1, column=1, sticky="ew", padx=(8, 0), ipady=9)
        self.status_label = tk.Label(body, textvariable=self.status_value, anchor="w", bg=c["ink"], fg=c["muted"], font=("Segoe UI Semibold", 10))
        self.status_label.pack(fill="x", pady=(20, 10))
        tk.Label(body, text="Настройки применяются сразу. Закройте окно — приём продолжит работать в трее.", anchor="w", justify="left", wraplength=480, bg=c["ink"], fg=c["muted"]).pack(fill="x")
        actions = tk.Frame(body, bg=c["ink"], pady=18)
        actions.pack(fill="x", side="bottom")
        tk.Button(actions, text="Скрыть", command=self.hide_settings, bg=c["ink"], fg=c["text"], activebackground=c["surface_alt"], activeforeground=c["text"], relief="flat", padx=16, pady=9).pack(side="right")
        tk.Button(actions, text="Применить и запустить", command=self.apply_settings, bg=c["accent"], fg=c["ink"], activebackground=c["accent_active"], activeforeground=c["ink"], relief="flat", font=("Segoe UI Semibold", 10), padx=18, pady=9, cursor="hand2").pack(side="right", padx=(0, 10))
        tk.Label(self.window, text=APP_AUTHOR, bg=c["surface"], fg=c["muted"], anchor="e", padx=28, pady=9, font=("Segoe UI", 9)).pack(fill="x", side="bottom")

    def apply_settings(self) -> None:
        try:
            port = int(self.port.get())
            if not 1 <= port <= 65535:
                raise ValueError
        except ValueError:
            self.set_status("Введите порт от 1 до 65535", error=True)
            self.port_entry.focus_set()
            return
        try:
            self.receiver.start(self.protocol.get().lower(), port)
        except OSError as exc:
            self.set_status(f"Не удалось открыть порт: {exc}", error=True)
            return
        self.icon.update_menu()

    def toggle(self, icon=None, item=None) -> None:
        if self.receiver.running:
            self.receiver.stop()
            self.set_status("Приём остановлен")
        else:
            self.root.after(0, self.apply_settings)
        self.icon.update_menu()

    def set_status(self, text: str, error: bool = False) -> None:
        self.status = text
        def update():
            self.status_value.set(text)
            if self.window is not None and self.window.winfo_exists():
                color = self.COLORS["danger"] if error else self.COLORS["success"] if self.receiver.running else self.COLORS["muted"]
                self.status_label.configure(fg=color)
            self.icon.update_menu()
        try:
            self.root.after(0, update)
        except RuntimeError:
            pass

    def hide_settings(self) -> None:
        self.window.withdraw()

    def quit(self, icon=None, item=None) -> None:
        self.receiver.stop()
        self.icon.stop()
        self.root.after(0, self.root.destroy)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Приём NMEA с телефона по IP")
    parser.add_argument("--proto", choices=["udp", "tcp"], default=DEFAULT_PROTOCOL)
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--tray", action="store_true", help="запустить приложение в системном трее")
    parser.add_argument("--about", action="store_true", help="показать сведения об авторстве")
    args = parser.parse_args()
    if args.about:
        print(f"{APP_NAME} — {APP_AUTHOR}")
        sys.exit(0)
    if not 1 <= args.port <= 65535:
        parser.error("--port должен быть от 1 до 65535")
    try:
        if args.tray:
            TrayReceiverApp(args.proto, args.port).run()
        elif args.proto == "udp":
            run_udp(args.port)
        else:
            run_tcp(args.port)
    except KeyboardInterrupt:
        sys.exit(0)
