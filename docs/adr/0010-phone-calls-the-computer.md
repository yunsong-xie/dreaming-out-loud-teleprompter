# The phone calls the computer, at home only

Two programs run on the computer. `server.py` is the MCP server: Claude Code starts it and talks to it directly, so it opens no network port. `receiver.py` is the only part on the network: it takes requests from the one paired phone.

The phone always calls the computer, never the other way round. It does so only on the home network, with the connection switched on, and while the app is open or a video is being copied. Until then, Claude's changes wait on the computer.

**A copy may go on off the screen**: if a video is being copied when you lock the phone or leave the app, the connection stays until the last waiting video is done, with a notification the whole time. Then it ends. The app never connects by itself from the background. At first it connected only while it was on the screen. That was dropped because copies stopped whenever the phone was locked.

**Pairing**: the computer shows a QR code that works once, for ten minutes. It carries the computer's address, its certificate fingerprint and a one-time code.

**Safety**

- All traffic is encrypted (TLS 1.3). The app accepts only the computer whose fingerprint was in the QR code.
- The receiver answers only devices on the home network, and only the paired phone gets in. 20 wrong tries block a device for ten minutes.
- The phone can list and create folders only inside the folders the computer allows, and add `.mp4` files. It can't read, change or delete anything there.
- A video gets its real name only after its checksum matches.
- The port is never forwarded on the router.

## Considered options

- **An MCP server in the cloud**: not now. It would work away from home, but it is a public address that needs a login.
- **An MCP server on the phone**: rejected. Android can stop it in the background, and the phone would have to accept connections.
- **A claude.ai connector**: it [must be reachable from the public internet](https://support.claude.com/en/articles/11175166-get-started-with-custom-connectors-using-remote-mcp), and this one shouldn't be. Claude Code on the computer is used instead.
