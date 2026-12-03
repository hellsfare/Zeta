"""Local mock of the Discord Gateway (v10, json, zlib-stream) for the JVM integration test."""
import asyncio, json, sys, zlib
import websockets

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
LOG = sys.argv[2] if len(sys.argv) > 2 else "events.jsonl"
state = {"conns": [], "noack": False, "sessions": 0}

def rec(**kw):
    with open(LOG, "a") as f:
        f.write(json.dumps(kw) + "\n")

async def gw(ws):
    z = zlib.compressobj()
    async def send(obj):
        await ws.send(z.compress(json.dumps(obj).encode()) + z.flush(zlib.Z_SYNC_FLUSH))
    state["conns"].append((ws, send))
    rec(ev="connect", path=ws.request.path)
    await send({"op": 10, "d": {"heartbeat_interval": 600}, "s": None, "t": None})
    seq = 0
    try:
        async for msg in ws:
            p = json.loads(msg)
            op, d = p["op"], p.get("d")
            if op == 1:
                rec(ev="heartbeat", seq=d)
                if not state["noack"]:
                    await send({"op": 11, "d": None})
            elif op == 2:
                rec(ev="identify", token=d["token"], props=d["properties"], presence=d.get("presence"), compress=d.get("compress"), intents=d.get("intents"))
                if d["token"] == "bad":
                    await ws.close(4004, "Authentication failed"); return
                state["sessions"] += 1
                seq += 1
                big = [{"id": str(10**17 + i), "name": "Guild %d" % i, "channels": [{"id": str(i * 7), "name": "x" * 50}] * 20} for i in range(400)]
                await send({"op": 0, "s": seq, "t": "READY", "d": {
                    "v": 10, "guilds": big, "session_id": "sess%d" % state["sessions"],
                    "resume_gateway_url": "ws://127.0.0.1:%d" % PORT,
                    "user": {"id": "80351110224678912", "username": "tester", "global_name": "Test \"User\" \u2603", "avatar": "a_abc"},
                    "read_state": {"entries": [{"id": "1", "x": "}{]["}] * 50}}})
            elif op == 3:
                rec(ev="presence", d=d)
            elif op == 6:
                rec(ev="resume", session=d["session_id"], seq=d["seq"])
                seq += 1
                await send({"op": 0, "s": seq, "t": "RESUMED", "d": {}})
    except websockets.ConnectionClosed:
        pass
    finally:
        rec(ev="disconnect")

async def control(ws):
    async for cmd in ws:
        live = [c for c in state["conns"] if c[0].state.name == "OPEN"]
        if cmd == "close4000" and live:
            await live[-1][0].close(4000, "Unknown error")
        elif cmd == "close4009" and live:
            await live[-1][0].close(4009, "Session timed out")
        elif cmd == "op7" and live:
            await live[-1][1]({"op": 7, "d": None})
        elif cmd == "noack":
            state["noack"] = True
        elif cmd == "ack":
            state["noack"] = False
        await ws.send("ok")

async def handler(ws):
    if ws.request.path.startswith("/control"):
        await control(ws)
    else:
        await gw(ws)

async def main():
    async with websockets.serve(handler, "127.0.0.1", PORT, max_size=None):
        print("ready", flush=True)
        await asyncio.Future()

asyncio.run(main())
