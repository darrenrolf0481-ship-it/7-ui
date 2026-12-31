"""End-to-end verification of Seven's LocalAgentServer + MCP stdio client."""
import json
import os
import subprocess
import sys
from pathlib import Path

from seven_gateway import call

cli = [sys.executable, str(Path(__file__).with_name("seven_gateway.py"))]
port = int(os.environ["SEVEN_PORT"])
admin_token = os.environ["SEVEN_TOKEN"]
chat_token = os.environ["SEVEN_CHAT_TOKEN"]

# 1. Wrong token -> 401 unauthorized
bad = call("status", port=port, token="00" * 32)
assert not bad["ok"] and bad["status"] == 401 and bad["error"] == "unauthorized", bad

# 2. chat_read scope works for read + send_chat, physically blocked (403) on revoke_chat_token
st = call("status", port=port, token=chat_token)
assert st["ok"] and st["result"]["tokenScope"] == "chat_read" and st["result"]["companion"] == "Seven", st
assert admin_token not in json.dumps(st) and chat_token not in json.dumps(st)

denied = call("revoke_chat_token", {"reason": "nope"}, port=port, token=chat_token)
assert not denied["ok"] and denied["status"] == 403 and denied["error"] == "insufficient_scope", denied

reply = call("send_chat", {"prompt": "Hello Seven"}, port=port, token=chat_token)
assert reply["ok"] and "Seven reply" in reply["result"]["reply"], reply

# 3. MCP stdio with admin_cli yanks chat_read -> instant 401 session_revoked + clean incident log
with subprocess.Popen(cli + ["mcp"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True) as mcp:
    def rpc(method, **params):
        print(json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params}), file=mcp.stdin, flush=True)
        return json.loads(mcp.stdout.readline())["result"]

    assert "tools" in rpc("initialize", protocolVersion="2025-11-25")["capabilities"]
    tools = {t["name"] for t in rpc("tools/list")["tools"]}
    assert tools == {"status", "messages", "memories", "journals", "memory_audit", "send_chat", "stop_chat", "revoke_chat_token"}, tools
    yank = json.loads(rpc("tools/call", name="revoke_chat_token", arguments={"reason": "test_yank"})["content"][0]["text"])
    assert yank["revoked"] is True and Path(yank["incidentLog"]).is_file(), yank
    log_txt = Path(yank["incidentLog"]).read_text(encoding="utf-8")
    assert admin_token not in log_txt and chat_token not in log_txt and "Hello Seven" not in log_txt
    mcp.stdin.close()
    assert mcp.wait(timeout=10) == 0

revoked = call("status", port=port, token=chat_token)
assert not revoked["ok"] and revoked["status"] == 401 and revoked["error"] == "session_revoked", revoked
assert call("status", port=port, token=admin_token)["ok"]
print("seven check_gateway.py PASSED")
