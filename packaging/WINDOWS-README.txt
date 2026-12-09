WINNER AI - Windows standalone server

Requirements:
- Windows 10/11 64-bit.
- No Python, Git, Docker, WSL, or development tools are required on the target PC.
- Internet connection is needed for remote AI provider calls and for downloading this package.

First run:
1. Extract the downloaded ZIP into a normal writable folder, for example C:\WINNER-AI.
2. Double-click WINNER-AI-SERVER.exe.
3. In the console window, create the administrator username and password when prompted.
4. Keep the console window open while the server is running.
5. Open http://127.0.0.1:8000/admin on the same PC and sign in.
6. Add your chosen AI provider and API key in the admin panel. Do not send API keys to anyone.

Data and security:
- The data folder and winner.env are created beside the EXE.
- Back up the entire data folder and winner.env. winner.env contains private authentication and encryption secrets.
- Do not upload winner.env or share it.
- This build binds to 127.0.0.1 only. It is intentionally not exposed directly to the internet.
- Internet access for other users is NOT enabled by this local-only build. A separately configured HTTPS tunnel and its public URL are required before changing the Android clients' backend address.
- Do not port-forward the server directly or expose the admin panel over plain HTTP.
- Voice calling requires a separately configured LiveKit server and credentials; this EXE alone does not provide the media server.

To stop the server, close the console window or press Ctrl+C.
