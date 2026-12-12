# Desktop capture guide (optional, machine-specific)

Local recipes for eyeballing the desktop app on Linux/X11. Not a contract and
not a CI gate: headless `cargo test` assertions are the primary UI validation
path. Screenshots are for the user to confirm visually — do not claim an
agent-captured screenshot is "verified".

## Preconditions

- `DISPLAY=:0` active; `xdotool` installed (`which xdotool || sudo apt-get install -y xdotool`); `wmctrl` available.
- The window title changes per screen (`Enclave - Chat`, …) and Cinnamon may not foreground new windows — always resolve and activate by numeric window ID.

## Launch and focus

The app maximizes itself on startup (`iced::window::maximize`):

```bash
DISPLAY=:0 cargo run -p enclave-desktop &
sleep 3
WINID=$(wmctrl -l | awk '/Enclave/ {print $1; exit}')
wmctrl -i -a "$WINID"
xdotool windowactivate "$WINID"
```

## Drive and capture

Resolve geometry relative to the window, click, wait ~1s for transitions:

```bash
eval "$(xdotool getwindowgeometry --shell "$WINID")"   # sets WIDTH, HEIGHT, X, Y
xdotool mousemove $((X + WIDTH - 60)) $((Y + 40)) click 1

gnome-screenshot -w -f /absolute/path/to/screenshot.png
# or: import -window "$WINID" /absolute/path/to/screenshot.png
```

Present captures to the user for visual confirmation.

## Cleanup

```bash
pkill -f "target/debug/enclave-desktop"
```