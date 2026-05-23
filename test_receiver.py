# DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0

#!/usr/bin/env python3
"""DecenP2P 测试接收�?
用法: python test_receiver.py [--port 48888] [--dir ./received] [--passwd <配对�?]
"""

import socket
import struct
import json
import hashlib
import os
import sys
import secrets
import threading
import argparse
from pathlib import Path

# L3 密码�?(ECDH + AES-GCM)
try:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives import serialization, hashes
    from cryptography.hazmat.primitives.kdf.hkdf import HKDF
    HAS_CRYPTO = True
except ImportError:
    HAS_CRYPTO = False
    print("[!] L3 需�?cryptography: pip install cryptography")

MAGIC = b"DP2P"
MSG_HANDSHAKE = 1
MSG_FILE_META  = 2
MSG_CHUNK_DATA = 3
MSG_CHUNK_ACK  = 4
MSG_COMPLETE   = 5
MSG_ERROR      = 6
MSG_DH_PUBKEY  = 7


def recv_exact(sock: socket.socket, n: int) -> bytes:
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("对方断开连接")
        buf += chunk
    return buf


def read_message(sock: socket.socket) -> tuple[int, dict]:
    magic = recv_exact(sock, 4)
    if magic != MAGIC:
        raise ValueError(f"魔数错误: {magic}")
    msg_type = struct.unpack("!B", recv_exact(sock, 1))[0]
    payload_len = struct.unpack("!I", recv_exact(sock, 4))[0]
    payload = json.loads(recv_exact(sock, payload_len).decode("utf-8"))
    return msg_type, payload


def send_message(sock: socket.socket, msg_type: int, payload: dict):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    sock.sendall(MAGIC)
    sock.sendall(struct.pack("!B", msg_type))
    sock.sendall(struct.pack("!I", len(data)))
    sock.sendall(data)


def handle_client(conn: socket.socket, addr: tuple, save_dir: Path, passwd: str = ""):
    peer_ip = addr[0]
    print(f"\n[+] 新连�? {peer_ip}")
    enc_level = 1
    current_file = None
    aesgcm = None  # L3 AES-GCM
    ec_priv = None  # L3 ECDH private key

    try:
        while True:
            msg_type, payload = read_message(conn)
            type_names = {1: "HANDSHAKE", 2: "FILE_META", 3: "CHUNK_DATA", 4: "CHUNK_ACK", 5: "COMPLETE", 6: "ERROR", 7: "DH_PUBKEY"}
            print(f"  �?{type_names.get(msg_type, '?')}  {json.dumps(payload, ensure_ascii=False)[:200]}")

            if msg_type == MSG_HANDSHAKE:
                enc_level = payload.get("encryption_level", 1)
                device_name = payload.get("device_name", "?")
                print(f"  �?设备: {device_name}, 加密等级: L{enc_level}")
                resp = {
                    "device_id": "test_receiver_01",
                    "device_name": "WinTestReceiver",
                    "paired": True,
                }
                if passwd:
                    challenge = secrets.token_hex(32)
                    resp["status"] = "verify_pairing"
                    resp["dh_public_key"] = challenge
                    send_message(conn, MSG_HANDSHAKE, resp)
                    print(f"  �?verify_pairing (challenge)")
                    mt, hash_payload = read_message(conn)
                    if mt != MSG_DH_PUBKEY:
                        print(f"  �?配对失败: 期望 DH_PUBKEY")
                        return
                    client_hash = hash_payload.get("pairing_code", "")
                    expected = hashlib.sha256((passwd + challenge).encode()).hexdigest()
                    if client_hash != expected:
                        send_message(conn, MSG_HANDSHAKE, {
                            "status": "pairing_failed",
                            "device_id": resp["device_id"],
                            "device_name": resp["device_name"],
                        })
                        print(f"  �?配对码错�?)
                        return
                    resp["status"] = "ok"
                    resp.pop("dh_public_key", None)
                else:
                    resp["status"] = "ok"
                # L3: 生成 ECDH 密钥�?                if enc_level >= 3 and HAS_CRYPTO:
                    ec_priv = ec.generate_private_key(ec.SECP256R1())
                    ec_pub_der = ec_priv.public_key().public_bytes(
                        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
                    resp["dh_public_key"] = base64.b64encode(ec_pub_der).decode()
                send_message(conn, MSG_HANDSHAKE, resp)
                print(f"  �?HANDSHAKE ok (L{enc_level})")

            elif msg_type == MSG_DH_PUBKEY:
                if enc_level >= 3 and HAS_CRYPTO and ec_priv:
                    pub_b64 = payload.get("dh_public_key", "")
                    if pub_b64:
                        import base64
                        peer_pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
                        shared = ec_priv.exchange(ec.ECDH(), peer_pub)
                        key = HKDF(algorithm=hashes.SHA256(), length=32, salt=None,
                                   info=b"decenp2p-dh").derive(shared)
                        aesgcm = AESGCM(key)
                        print(f"  �?ECDH 密钥交换完成")

            elif msg_type == MSG_FILE_META:
                file_id = payload.get("file_id", "")
                file_name = payload.get("file_name", "unknown")
                file_size = payload.get("file_size", 0)
                total_chunks = payload.get("total_chunks", 0)
                chunk_size = payload.get("chunk_size", 1048576)
                print(f"  �?文件: {file_name} ({file_size/1024/1024:.1f}MB, {total_chunks} chunks@{chunk_size/1024:.0f}KB)")

                save_path = save_dir / file_name
                bitmap = bytearray((total_chunks + 7) // 8)
                f = open(save_path, "wb")
                f.truncate(file_size)
                f.close()
                f = open(save_path, "r+b")

                current_file = {
                    "file_id": file_id,
                    "file_name": file_name,
                    "file_size": file_size,
                    "total_chunks": total_chunks,
                    "chunk_size": chunk_size,
                    "bitmap": bitmap,
                    "file": f,
                    "save_path": str(save_path),
                }

                resp = {
                    "status": "ready",
                    "file_id": file_id,
                    "bitmap": bitmap.hex(),
                }
                send_message(conn, MSG_FILE_META, resp)
                print(f"  �?FILE_META ready (bitmap: {len(bitmap)}B)")

            elif msg_type == MSG_CHUNK_DATA:
                if current_file is None:
                    print(f"  �?未收�?FILE_META 先收�?CHUNK_DATA, 跳过")
                    send_message(conn, MSG_ERROR, {"file_id": "", "message": "no_file_meta"})
                    continue

                file_id = payload.get("file_id", "")
                chunk_index = payload.get("chunk_index", 0)
                data_hex = payload.get("data", "")
                hash_received = payload.get("hash", "")

                chunk_bytes = bytes.fromhex(data_hex)

                # L3: 解密
                if enc_level >= 3 and aesgcm:
                    nonce = chunk_bytes[:12]
                    ct = chunk_bytes[12:]
                    chunk_bytes = aesgcm.decrypt(nonce, ct, None)
                    print(f"  �?chunk {chunk_index}: 解密成功 ({len(chunk_bytes)}B)")

                # L2: SHA-256 校验
                if enc_level >= 2 and hash_received:
                    calc_hash = hashlib.sha256(chunk_bytes).hexdigest()
                    if calc_hash != hash_received:
                        print(f"  �?chunk {chunk_index}: hash 不匹�? 收到={hash_received[:16]}..., 计算={calc_hash[:16]}...")
                        send_message(conn, MSG_ERROR, {"file_id": file_id, "message": "hash_mismatch"})
                        continue

                # 写入文件
                offset = chunk_index * current_file["chunk_size"]
                current_file["file"].seek(offset)
                current_file["file"].write(chunk_bytes)
                current_file["file"].flush()

                # 更新 bitmap
                byte_idx = chunk_index // 8
                bit_idx = chunk_index % 8
                current_file["bitmap"][byte_idx] |= (1 << bit_idx)

                send_message(conn, MSG_CHUNK_ACK, {
                    "file_id": file_id,
                    "chunk_index": chunk_index,
                    "status": "ok",
                })

                progress = sum(bin(b).count("1") for b in current_file["bitmap"]) / current_file["total_chunks"] * 100
                print(f"  �?chunk {chunk_index + 1}/{current_file['total_chunks']} ({progress:.0f}%)", end="\r" if progress < 100 else "\n")

            elif msg_type == MSG_COMPLETE:
                if current_file:
                    current_file["file"].close()
                    print(f"  �?传输完成: {current_file['file_name']} -> {current_file['save_path']}")
                    current_file = None
                send_message(conn, MSG_COMPLETE, {
                    "file_id": payload.get("file_id", ""),
                    "status": "completed",
                })

            elif msg_type == MSG_ERROR:
                print(f"  �?对方报错: {payload.get('message', '?')}")

    except (ConnectionError, OSError) as e:
        print(f"  �?连接断开: {e}")
    except Exception as e:
        print(f"  �?异常: {type(e).__name__}: {e}")
    finally:
        if current_file:
            try:
                current_file["file"].close()
            except:
                pass
        try:
            conn.close()
        except:
            pass
        print(f"[-] 连接关闭: {peer_ip}")


def udp_discovery_service(tcp_port: int, stop_event: threading.Event):
    """UDP 发现服务 �?同时监听安卓广播 + 主动广播自身, 双向发现"""
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("0.0.0.0", 47777))
    sock.settimeout(1.0)

    device_id = "win_test_01"
    device_name = "WinTestReceiver"
    broadcast_msg = f"DP2P|{device_id}|{device_name}|{tcp_port}|0".encode("utf-8")

    print(f"  [UDP] 发现服务已启�?(bind 0.0.0.0:47777)")
    print(f"  [UDP] 广播内容: DP2P|{device_name}|:{tcp_port}")

    last_broadcast = 0
    while not stop_event.is_set():
        # 1. 接收安卓广播
        try:
            data, addr = sock.recvfrom(4096)
            msg = data.decode("utf-8", errors="replace").strip()
            parts = msg.split("|")
            if len(parts) >= 4 and parts[0] == "DP2P" and parts[1] not in ("PAIR_REQ", "PAIR_ACK"):
                dev_name = parts[2] if len(parts) > 2 else "?"
                dev_port = parts[3] if len(parts) > 3 else "?"
                print(f"  [UDP] �?发现安卓设备: {dev_name} @ {addr[0]}:{dev_port}")
                # 收到安卓广播后立即回�? 让安卓也能发现我�?                sock.sendto(broadcast_msg, (addr[0], 47777))
        except socket.timeout:
            pass
        except Exception as e:
            print(f"  [UDP] 接收错误: {e}")

        # 2. �?3 秒主动广�?        import time
        if time.time() - last_broadcast >= 3.0:
            try:
                sock.sendto(broadcast_msg, ("255.255.255.255", 47777))
            except Exception as e:
                print(f"  [UDP] 广播错误: {e}")
            last_broadcast = time.time()

    sock.close()


def main():
    parser = argparse.ArgumentParser(description="DecenP2P 测试接收�?)
    parser.add_argument("--port", type=int, default=48888, help="TCP 监听端口 (默认 48888)")
    parser.add_argument("--dir", type=str, default="./received", help="文件保存目录 (默认 ./received)")
    parser.add_argument("--passwd", type=str, default="", help="配对�?(不填则不启用)")
    parser.add_argument("--no-udp", action="store_true", help="禁用 UDP 广播发现")
    args = parser.parse_args()

    save_dir = Path(args.dir)
    save_dir.mkdir(parents=True, exist_ok=True)

    server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    server.bind(("0.0.0.0", args.port))
    server.listen(5)

    local_ip = socket.gethostbyname(socket.gethostname())
    # 如果 hostname 解析失败, 尝试通过连接外部获取
    if local_ip.startswith("127."):
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(("8.8.8.8", 80))
            local_ip = s.getsockname()[0]
            s.close()
        except:
            pass

    print(f"========================================")
    print(f"  DecenP2P 测试接收�?)
    print(f"  本机 IP:  {local_ip}")
    print(f"  TCP 端口: {args.port}")
    print(f"  保存目录: {save_dir.absolute()}")
    if args.passwd:
        print(f"  配对�? {args.passwd}")
    print(f"========================================")

    stop_udp = threading.Event()
    if not args.no_udp:
        udp_thread = threading.Thread(target=udp_discovery_service, args=(args.port, stop_udp), daemon=True)
        udp_thread.start()

    print(f"  等待安卓端连�?..\n")

    try:
        while True:
            conn, addr = server.accept()
            t = threading.Thread(target=handle_client, args=(conn, addr, save_dir, args.passwd), daemon=True)
            t.start()
    except KeyboardInterrupt:
        print("\n关闭�?..")
    finally:
        stop_udp.set()
        server.close()


if __name__ == "__main__":
    main()
