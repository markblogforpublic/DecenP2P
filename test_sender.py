# DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0

#!/usr/bin/env python3
"""DecenP2P 测试发送端 (Win �?安卓)

两步操作:
  python test_sender.py scan          # �?�? 扫描局域网安卓设备
  python test_sender.py send <文件>   # �?�? 发送文�?(自动用上次扫描到�?IP)
  python test_sender.py send --ip 192.168.1.100 <文件>  # 或手动指�?IP

加密级别: --level 1/2/3/4 (默认 2)
"""

import socket
import struct
import json
import hashlib
import os
import sys
import argparse
import time
from pathlib import Path

# ── 密码�?──
try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives import serialization, hashes
    from cryptography.hazmat.primitives.kdf.hkdf import HKDF
    HAS_CRYPTO = True
except ImportError:
    HAS_CRYPTO = False

MAGIC = b"DP2P"
MSG_HANDSHAKE = 1
MSG_FILE_META = 2
MSG_CHUNK_DATA = 3
MSG_CHUNK_ACK = 4
MSG_COMPLETE = 5
MSG_ERROR = 6
MSG_DH_PUBKEY = 7

# ── 工具函数 ──
def recv_exact(sock, n):
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("对方断开连接")
        buf += chunk
    return buf

def read_message(sock):
    magic = recv_exact(sock, 4)
    if magic != MAGIC:
        raise ValueError(f"魔数错误: {magic}")
    msg_type = struct.unpack("!B", recv_exact(sock, 1))[0]
    payload_len = struct.unpack("!I", recv_exact(sock, 4))[0]
    return msg_type, json.loads(recv_exact(sock, payload_len).decode("utf-8"))

def send_message(sock, msg_type, payload):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    sock.sendall(MAGIC)
    sock.sendall(struct.pack("!B", msg_type))
    sock.sendall(struct.pack("!I", len(data)))
    sock.sendall(data)

def chunk_size_for(size):
    if size < 10 * 1024 * 1024:       return 1024 * 1024
    elif size < 100 * 1024 * 1024:    return 4 * 1024 * 1024
    elif size < 1024 * 1024 * 1024:   return 8 * 1024 * 1024
    else:                             return 16 * 1024 * 1024

def get_subnet_broadcasts():
    """获取各网卡的子网广播地址"""
    import platform
    addrs = []
    try:
        if platform.system() == "Windows":
            import subprocess
            out = subprocess.check_output("ipconfig", encoding="gbk", errors="replace")
            for line in out.splitlines():
                if "IPv4" in line or "IP Address" in line:
                    parts = line.split(":")
                    if len(parts) >= 2:
                        ip = parts[-1].strip()
                        if ip and not ip.startswith("127.") and not ip.startswith("169.254"):
                            # guess /24 subnet
                            subnet = ".".join(ip.split(".")[:3]) + ".255"
                            addrs.append(subnet)
        else:
            import netifaces
            for iface in netifaces.interfaces():
                addrs_v4 = netifaces.ifaddresses(iface).get(netifaces.AF_INET, [])
                for a in addrs_v4:
                    ip = a.get("addr", "")
                    mask = a.get("netmask", "255.255.255.0")
                    if ip and not ip.startswith("127."):
                        # calculate broadcast
                        ip_parts = [int(x) for x in ip.split(".")]
                        mask_parts = [int(x) for x in mask.split(".")]
                        bc = ".".join(str((ip_parts[i] | (255 ^ mask_parts[i]))) for i in range(4))
                        addrs.append(bc)
    except:
        pass
    addrs.append("255.255.255.255")
    return list(set(addrs))


# ══════════════════════════════════════════════�?#  �?�? 扫描
# ══════════════════════════════════════════════�?def cmd_scan():
    """扫描局域网内的安卓设备"""
    print("正在扫描局域网安卓设备...")
    print("(请确保安卓已打开 DecenP2P, 停在任意标签�?\n")

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("0.0.0.0", 47777))
    except OSError:
        print("[!] 端口 47777 被占�? 请先关闭 test_receiver.py")
        return

    sock.settimeout(0.5)
    req = f"DP2P|win_sender|WinSender|48888|0".encode("utf-8")

    broadcasts = get_subnet_broadcasts()
    print(f"  广播目标: {', '.join(broadcasts)}")

    devices = {}  # ip -> (name, port)
    start = time.time()
    MAX_SCAN = 10  # seconds

    while time.time() - start < MAX_SCAN:
        # 向所有子网广�?        for bc in broadcasts:
            try:
                sock.sendto(req, (bc, 47777))
            except:
                pass

        # 接收响应 (安卓的周期广�?
        try:
            data, addr = sock.recvfrom(4096)
            msg = data.decode("utf-8", errors="replace").strip()
            parts = msg.split("|")
            if len(parts) >= 4 and parts[0] == "DP2P" and parts[1] not in ("PAIR_REQ", "PAIR_ACK", "win_sender", "win_test_01"):
                name = parts[2]
                port = int(parts[3]) if parts[3].isdigit() else 48888
                if addr[0] not in devices:
                    devices[addr[0]] = (name, port)
                    print(f"  �?发现: {name}  @  {addr[0]}:{port}")
        except socket.timeout:
            pass

        time.sleep(0.2)

    sock.close()

    # 结果
    if not devices:
        print(f"\n  [!] 未发现安卓设�?)
        print(f"  请确�?")
        print(f"  1. 手机和电脑连的同一�?Wi-Fi")
        print(f"  2. 安卓 DecenP2P App 已打开")
        print(f"  3. Win 防火墙放行了 UDP 47777")
        print(f"  手动查找安卓 IP: 设置 �?WLAN �?点击当前网络 �?IP 地址")
    else:
        # 保存到文件供�?步使�?        ip = list(devices.keys())[0]
        name, port = devices[ip]
        cache = {"ip": ip, "port": port, "name": name}
        with open(".p2p_last_device.json", "w") as f:
            json.dump(cache, f)
        print(f"\n  �?已选择: {name} @ {ip}:{port}")
        print(f"  下一�? python test_sender.py send <文件路径>")


# ══════════════════════════════════════════════�?#  �?�? 发�?# ══════════════════════════════════════════════�?
class CryptoSession:
    def __init__(self, level):
        self.level = level
        self.aesgcm = None
        self.ec_private_key = None

    def generate_dh(self):
        self.ec_private_key = ec.generate_private_key(ec.SECP256R1())
        return self.ec_private_key.public_key().public_bytes(
            encoding=serialization.Encoding.DER,
            format=serialization.PublicFormat.SubjectPublicKeyInfo
        )

    def set_peer_key(self, peer_der):
        if not peer_der:
            return
        peer_pub = serialization.load_der_public_key(peer_der)
        shared = self.ec_private_key.exchange(ec.ECDH(), peer_pub)
        key_material = HKDF(algorithm=hashes.SHA256(), length=32, salt=None, info=b"decenp2p-dh").derive(shared)
        self.aesgcm = AESGCM(key_material)

    def encrypt_chunk(self, data):
        nonce = os.urandom(12)
        ct = self.aesgcm.encrypt(nonce, data, None)
        return nonce + ct


def send_one_file(filepath, ip, port, enc_level, passwd=None):
    path = Path(filepath)
    if not path.exists():
        print(f"  �?文件不存�? {filepath}")
        return False

    file_size = path.stat().st_size
    chunk_sz = chunk_size_for(file_size)
    total_chunks = (file_size + chunk_sz - 1) // chunk_sz
    file_id = hashlib.md5(f"{path.name}{file_size}{time.time()}".encode()).hexdigest()

    print(f"  {path.name}  ({file_size/1024/1024:.1f}MB, {total_chunks} chunks)")

    # 连接
    if enc_level >= 4:
        import ssl
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        sock = ctx.wrap_socket(socket.socket(socket.AF_INET), server_hostname=ip)
        sock.settimeout(30)
        sock.connect((ip, port))
    else:
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.settimeout(30)
        sock.connect((ip, port))

    crypto = CryptoSession(enc_level) if (enc_level >= 3 and HAS_CRYPTO) else None

    try:
        # HANDSHAKE (含配对码)
        hs_payload = {
            "device_id": "win_sender", "device_name": "WinSender",
            "encryption_level": enc_level if (enc_level <= 3 or not HAS_CRYPTO) else 3
        }
        if passwd:
            hs_payload["pairing_code"] = passwd
        print(f"  �?HANDSHAKE")
        send_message(sock, MSG_HANDSHAKE, hs_payload)
        _, hr = read_message(sock)
        print(f"  �?{hr}")

        # 检查握手状�?        hs_status = hr.get("status", "")
        if hs_status == "verify_pairing":
            print(f"  �?配对验证�?..")
            challenge = hr.get("dh_public_key")
            if not challenge or not passwd:
                print(f"  �?需要配对码! --passwd <配对�?")
                return False

            # sha256(passwd + challenge)
            client_hash = hashlib.sha256((passwd + challenge).encode("utf-8")).hexdigest()
            send_message(sock, MSG_DH_PUBKEY, {"pairing_code": client_hash})

            _, hr = read_message(sock)
            hs_status = hr.get("status", "")
            if hs_status == "pairing_failed":
                print(f"  �?配对码错�?")
                return False
            if hs_status != "ok":
                print(f"  �?配对失败: {hs_status}")
                return False
            print(f"  �?配对验证通过")

        if hs_status == "pairing_required":
            print(f"  �?需要配对码! �?--passwd <配对�? 重试")
            return False
        if hs_status == "pairing_failed":
            print(f"  �?配对码错�?")
            return False
        if hs_status == "rejected":
            print(f"  �?对方拒绝接收")
            return False

        print(f"  �?{hr.get('device_name', '?')} (配对: {hr.get('paired')})")

        # DH
        if crypto and HAS_CRYPTO:
            peer_b64 = hr.get("dh_public_key", "")
            if peer_b64:
                import base64
                peer_der = base64.b64decode(peer_b64) if peer_b64 else b""
                my_pub = crypto.generate_dh()
                crypto.set_peer_key(peer_der or None)
                print(f"  �?DH_PUBKEY")
                send_message(sock, MSG_DH_PUBKEY,
                    {"dh_public_key": base64.b64encode(my_pub).decode()})

        # FILE_META
        meta = {
            "file_id": file_id, "file_name": path.name,
            "file_size": file_size, "total_chunks": total_chunks,
            "chunk_size": chunk_sz, "peer_name": "WinSender"
        }
        print(f"  �?FILE_META {meta}")
        send_message(sock, MSG_FILE_META, meta)
        mt, mr = read_message(sock)
        print(f"  �?[{mt}] {mr}")

        if mt == MSG_ERROR:
            print(f"  �?服务端错�? {mr.get('message', '?')}")
            return False

        # 发送分�?        ok = 0
        with open(path, "rb") as f:
            for idx in range(total_chunks):
                f.seek(idx * chunk_sz)
                chunk = f.read(min(chunk_sz, file_size - idx * chunk_sz))
                h = hashlib.sha256(chunk).hexdigest() if enc_level >= 2 else ""
                if crypto and HAS_CRYPTO and crypto.aesgcm:
                    chunk = crypto.encrypt_chunk(chunk)
                send_message(sock, MSG_CHUNK_DATA, {
                    "file_id": file_id, "chunk_index": idx,
                    "data": chunk.hex(), "hash": h
                })
                at, ack = read_message(sock)
                if ack.get("status") != "ok":
                    print(f"\n  �?chunk {idx} 失败: {ack}")
                    break
                ok += 1
                pct = (idx + 1) / total_chunks * 100
                print(f"\r  [{'�? * int(pct/5)}{'�? * (20 - int(pct/5))}] {pct:.0f}%", end="")
        print()

        # COMPLETE
        print(f"  �?COMPLETE")
        send_message(sock, MSG_COMPLETE, {"file_id": file_id})
        ct, done = read_message(sock)
        print(f"  �?[{ct}] {done}")
        print(f"  �?完成! ({ok}/{total_chunks} chunks ok) -> {path.name}")

    except Exception as e:
        import traceback
        traceback.print_exc()
        print(f"\n  �?{type(e).__name__}: {e}")
        return False
    finally:
        sock.close()


def send_files(filepaths, ip, port, enc_level, passwd=None):
    """批量发送多个文�? 复用同一�?TCP 连接"""
    ok = 0
    sock = None
    try:
        if enc_level >= 4:
            import ssl
            ctx = ssl.create_default_context()
            ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
            sock = ctx.wrap_socket(socket.socket(socket.AF_INET), server_hostname=ip)
        else:
            sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        sock.settimeout(30)
        sock.connect((ip, port))

        crypto = CryptoSession(enc_level) if (enc_level >= 3 and HAS_CRYPTO) else None

        hs_payload = {"device_id": "win_sender", "device_name": "WinSender",
                      "encryption_level": enc_level if (enc_level <= 3 or not HAS_CRYPTO) else 3}
        if passwd: hs_payload["pairing_code"] = passwd
        send_message(sock, MSG_HANDSHAKE, hs_payload)
        _, hr = read_message(sock)
        hs_status = hr.get("status", "")
        if hs_status == "verify_pairing":
            challenge = hr.get("dh_public_key")
            if not challenge or not passwd:
                print(f"  �?需要配对码!")
                return 0
            client_hash = hashlib.sha256((passwd + challenge).encode("utf-8")).hexdigest()
            send_message(sock, MSG_DH_PUBKEY, {"pairing_code": client_hash})
            _, hr = read_message(sock)
            hs_status = hr.get("status", "")
            if hs_status != "ok":
                print(f"  �?配对码错�?")
                return 0
            print(f"  �?配对验证通过")
        elif hs_status in ("pairing_failed", "pairing_required", "rejected"):
            print(f"  �?{hs_status}")
            return 0
        print(f"  �?{hr.get('device_name', '?')}")

        if crypto and HAS_CRYPTO:
            peer_b64 = hr.get("dh_public_key", "")
            if peer_b64:
                import base64
                peer_der = base64.b64decode(peer_b64) if peer_b64 else b""
                my_pub = crypto.generate_dh()
                crypto.set_peer_key(peer_der or None)
                send_message(sock, MSG_DH_PUBKEY, {"dh_public_key": base64.b64encode(my_pub).decode()})

        for filepath in filepaths:
            print()
            if send_one_over_socket(sock, filepath, crypto, enc_level):
                ok += 1
    except Exception as e:
        import traceback; traceback.print_exc()
        print(f"  �?{e}")
    finally:
        try: sock.close()
        except: pass
    return ok


def send_one_over_socket(sock, filepath, crypto, enc_level):
    path = Path(filepath)
    if not path.exists(): return False
    file_size = path.stat().st_size
    chunk_sz = chunk_size_for(file_size)
    total_chunks = (file_size + chunk_sz - 1) // chunk_sz
    file_id = hashlib.md5(f"{path.name}{file_size}{time.time()}".encode()).hexdigest()
    print(f"  {path.name} ({file_size/1024/1024:.1f}MB, {total_chunks} chunks)")
    try:
        send_message(sock, MSG_FILE_META, {
            "file_id": file_id, "file_name": path.name,
            "file_size": file_size, "total_chunks": total_chunks,
            "chunk_size": chunk_sz, "peer_name": "WinSender"
        })
        mt, mr = read_message(sock)
        if mt == MSG_ERROR:
            print(f"  �?{mr.get('message', '?')}"); return False
        ok = 0
        with open(path, "rb") as f:
            for idx in range(total_chunks):
                f.seek(idx * chunk_sz)
                chunk = f.read(min(chunk_sz, file_size - idx * chunk_sz))
                h = hashlib.sha256(chunk).hexdigest() if enc_level >= 2 else ""
                if crypto and HAS_CRYPTO and crypto.aesgcm:
                    chunk = crypto.encrypt_chunk(chunk)
                send_message(sock, MSG_CHUNK_DATA, {
                    "file_id": file_id, "chunk_index": idx,
                    "data": chunk.hex(), "hash": h
                })
                _, ack = read_message(sock)
                if ack.get("status") == "ok": ok += 1
                pct = (idx + 1) / total_chunks * 100
                print(f"\r  [{'�? * int(pct/5)}{'�? * (20 - int(pct/5))}] {pct:.0f}%", end="")
        print()
        send_message(sock, MSG_COMPLETE, {"file_id": file_id})
        _, done = read_message(sock)
        print(f"  �?完成 ({ok}/{total_chunks})")
        return ok == total_chunks
    except Exception as e:
        print(f"\n  �?{e}"); return False


def cmd_send(args):
    if args.level >= 3 and not HAS_CRYPTO:
        print("[!] L3/L4 需�?cryptography: pip install cryptography")
        args.level = 2

    # 确定目标 IP
    if args.ip:
        target_ip = args.ip
        target_port = args.port
    else:
        try:
            with open(".p2p_last_device.json") as f:
                cache = json.load(f)
            target_ip = cache["ip"]
            target_port = cache.get("port", 48888)
            print(f"  使用上次扫描到的设备: {cache.get('name','?')} @ {target_ip}:{target_port}")
        except:
            print("[!] 没有扫描记录, 请先 scan 或指�?--ip")
            return

    print(f"目标: {target_ip}:{target_port}  加密: L{args.level}")
    ok = send_files(args.files, target_ip, target_port, args.level, args.passwd)
    print(f"\n完成: {ok}/{len(args.files)}")


# ══════════════════════════════════════════════�?#  Main
# ══════════════════════════════════════════════�?def main():
    parser = argparse.ArgumentParser(description="DecenP2P 测试发送端")
    sub = parser.add_subparsers(dest="cmd")

    p_scan = sub.add_parser("scan", help="扫描局域网安卓设备")

    p_send = sub.add_parser("send", help="发送文件到安卓")
    p_send.add_argument("files", nargs="+", help="文件路径")
    p_send.add_argument("--level", type=int, default=2, choices=[1,2,3,4])
    p_send.add_argument("--passwd", type=str, default=None, help="配对�?)
    p_send.add_argument("--ip", type=str, default=None)
    p_send.add_argument("--port", type=int, default=48888)

    args = parser.parse_args()

    if args.cmd == "scan":
        cmd_scan()
    elif args.cmd == "send":
        cmd_send(args)
    else:
        parser.print_help()


if __name__ == "__main__":
    main()
