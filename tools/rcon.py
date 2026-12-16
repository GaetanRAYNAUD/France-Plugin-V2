"""Send commands to the Paper dev server over RCON and print the replies.

Usage: python -I tools/rcon.py "<command>" ["<command>" ...]

Reads the port and password from France-Plugin/run/server.properties, where `./gradlew runServer`
turns RCON on (build.gradle.kts, enableDevRcon). Commands are given without the leading slash,
e.g. "rendermap gps 48.860622 2.347965 64". Needs nothing but Python 3.
"""
import pathlib
import re
import socket
import struct
import sys

PROPERTIES = pathlib.Path(__file__).resolve().parent.parent / 'France-Plugin' / 'run' / 'server.properties'

LOGIN, COMMAND = 3, 2
CHUNK = 4096
FORMATTING = re.compile('\u00a7.')  # legacy colour and style codes


def read_properties():
    values = {}
    for line in PROPERTIES.read_text(encoding='utf-8').splitlines():
        if '=' in line and not line.lstrip().startswith('#'):
            key, value = line.split('=', 1)
            values[key.strip()] = value.strip()
    if values.get('enable-rcon') != 'true' or not values.get('rcon.password'):
        raise SystemExit(f'RCON is off in {PROPERTIES}: start the server with ./gradlew runServer')
    return int(values.get('rcon.port', '25575')), values['rcon.password']


def send(sock, request_id, kind, body):
    payload = struct.pack('<ii', request_id, kind) + body.encode('utf-8') + b'\x00\x00'
    sock.sendall(struct.pack('<i', len(payload)) + payload)


def receive(sock):
    def exactly(size):
        data = b''
        while len(data) < size:
            chunk = sock.recv(size - len(data))
            if not chunk:
                raise SystemExit('RCON connection closed by the server')
            data += chunk
        return data

    length = struct.unpack('<i', exactly(4))[0]
    packet = exactly(length)
    request_id, _ = struct.unpack('<ii', packet[:8])
    body = packet[8:-2]
    try:
        text = body.decode('utf-8')
    except UnicodeDecodeError:  # Paper sends console text in ISO-8859-1
        text = body.decode('latin-1')
    return request_id, FORMATTING.sub('', text)


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    sys.stdout.reconfigure(encoding='utf-8')  # Windows pipes default to the ANSI code page
    port, password = read_properties()
    with socket.create_connection(('127.0.0.1', port), timeout=600) as sock:
        send(sock, 1, LOGIN, password)
        if receive(sock)[0] == -1:
            raise SystemExit('RCON login refused: wrong password')
        for index, command in enumerate(sys.argv[1:], start=2):
            send(sock, index, COMMAND, command.lstrip('/'))
            # Minecraft cuts a reply into packets of 4096 characters: a full packet may be followed by
            # more. The rest, if any, is already sent, so a short wait tells an exact 4096 apart.
            parts = [receive(sock)[1]]
            while len(parts[-1]) == CHUNK:
                sock.settimeout(2)
                try:
                    parts.append(receive(sock)[1])
                except TimeoutError:
                    break
                finally:
                    sock.settimeout(600)
            print(''.join(parts), flush=True)


if __name__ == '__main__':
    main()
