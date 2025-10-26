# P2P File Sharing Application

A simple peer-to-peer file sharing app built in Java using Swing and sockets.  
Multiple users on the same network can discover each other automatically and share files directly.

---

## 🚀 Features

- No central server needed. Devices automatically discover peers on the same LAN.
- Send files by selecting the peer and choosing a file.
- Choose where incoming files should be saved.
- Simple and clean Swing UI.
- Automatic presence broadcast every 5 seconds.
- Duplicate file name handling when saving.

---

## 🛠️ Technologies Used

- Java
- Swing
- TCP + UDP Networking
- ExecutorService for concurrency

---

## 📌 How It Works

| Component | Role |
|----------|------|
| UDP Broadcast | Announces presence to other peers and listens for responses |
| TCP Socket Server | Handles file transfer requests |
| Swing UI | Displays peers and logs, allows sending files |

Each instance starts a file server on a random available port and broadcasts **DISCOVERY packets**.  
When peers detect each other, they show up in the UI list.


