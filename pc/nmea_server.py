#!/usr/bin/env python3
import argparse
import socket
import sys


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
        buf = b""
        try:
            while True:
                chunk = conn.recv(4096)
                if not chunk:
                    break
                buf += chunk
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    line = line.decode(errors="replace").strip()
                    if line:
                        print(f"[{addr[0]}] {line}")
        finally:
            conn.close()
            print(f"Отключился {addr[0]}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Приём NMEA с телефона по IP")
    parser.add_argument("--proto", choices=["udp", "tcp"], default="udp")
    parser.add_argument("--port", type=int, default=10110)
    args = parser.parse_args()

    try:
        if args.proto == "udp":
            run_udp(args.port)
        else:
            run_tcp(args.port)
    except KeyboardInterrupt:
        sys.exit(0)
