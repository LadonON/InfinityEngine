"""A small RCON client for the local test server. The password is read from server.properties and never printed."""
import re
import socket
import struct
import sys
from pathlib import Path

PROPS = (Path(__file__).resolve().parents[4] / "server/server.properties").read_text(encoding="utf-8")
PROP = lambda k: re.search(rf"^{re.escape(k)}=(.*)$", PROPS, re.M).group(1).strip()


class Rcon:
    def __init__(self):
        self.s = socket.create_connection(("127.0.0.1", int(PROP("rcon.port"))), 10)
        self.call(3, PROP("rcon.password"))

    def call(self, kind, text):
        body = struct.pack("<ii", 7, kind) + text.encode() + b"\0\0"
        self.s.sendall(struct.pack("<i", len(body)) + body)
        n = struct.unpack("<i", self.read(4))[0]
        return self.read(n)[8:-2].decode("utf-8", "replace")

    def read(self, n):
        out = b""
        while len(out) < n:
            part = self.s.recv(n - len(out))
            if not part:
                raise ConnectionError("rcon closed")
            out += part
        return out

    def __call__(self, command):
        return self.call(2, command).strip()


if __name__ == "__main__":
    r = Rcon()
    for c in sys.argv[1:]:
        print(f"> {c}\n{r(c)}")
