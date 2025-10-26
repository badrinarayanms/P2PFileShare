package org.example;
import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.*;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

public class P2PFileShare extends JFrame {
    private static final int DISCOVERY_PORT = 8888;
    private int fileTransferPort;
    private static final String DISCOVERY_MSG = "P2P_DISCOVER";
    private static final String DISCOVERY_RESPONSE = "P2P_RESPONSE";

    // Inner class to store peer information
    static class PeerInfo {
        InetAddress address;
        int port;

        PeerInfo(InetAddress address, int port) {
            this.address = address;
            this.port = port;
        }
    }

    private String peerName;
    private DefaultListModel<String> peerListModel;
    private Map<String, PeerInfo> peers;
    private JTextArea logArea;
    private ServerSocket fileServer;
    private ExecutorService executor;
    private File defaultSaveDirectory;

    public P2PFileShare(String name) {
        this.peerName = name;
        this.peers = new ConcurrentHashMap<>();
        this.peerListModel = new DefaultListModel<>();
        this.executor = Executors.newCachedThreadPool();
        this.defaultSaveDirectory = new File(System.getProperty("user.home") + "/Downloads");

        // Start file server first to get the port
        startFileServer();

        initUI();
        startDiscoveryListener();
        broadcastPresence();

        // Periodic discovery broadcast
        Timer timer = new Timer(5000, e -> broadcastPresence());
        timer.start();
    }

    private void initUI() {
        setTitle("P2P File Share - " + peerName);
        setSize(700, 500);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        // Top panel with peer name
        JPanel topPanel = new JPanel();
        topPanel.setBorder(new EmptyBorder(10, 10, 5, 10));
        topPanel.add(new JLabel("Your Name: " + peerName));

        JButton changeDirBtn = new JButton("Change Save Folder");
        changeDirBtn.addActionListener(e -> changeSaveDirectory());
        topPanel.add(Box.createHorizontalStrut(20));
        topPanel.add(changeDirBtn);

        add(topPanel, BorderLayout.NORTH);

        // Center panel with peers and log
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);

        // Left: Peer list
        JPanel leftPanel = new JPanel(new BorderLayout(5, 5));
        leftPanel.setBorder(new EmptyBorder(5, 10, 5, 5));
        leftPanel.add(new JLabel("Available Peers:"), BorderLayout.NORTH);

        JList<String> peerList = new JList<>(peerListModel);
        peerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane peerScroll = new JScrollPane(peerList);
        leftPanel.add(peerScroll, BorderLayout.CENTER);

        JButton sendBtn = new JButton("Send File to Selected Peer");
        sendBtn.addActionListener(e -> sendFile(peerList.getSelectedValue()));
        leftPanel.add(sendBtn, BorderLayout.SOUTH);

        // Right: Log area
        JPanel rightPanel = new JPanel(new BorderLayout(5, 5));
        rightPanel.setBorder(new EmptyBorder(5, 5, 5, 10));
        rightPanel.add(new JLabel("Activity Log:"), BorderLayout.NORTH);

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane logScroll = new JScrollPane(logArea);
        rightPanel.add(logScroll, BorderLayout.CENTER);

        splitPane.setLeftComponent(leftPanel);
        splitPane.setRightComponent(rightPanel);
        splitPane.setDividerLocation(250);

        add(splitPane, BorderLayout.CENTER);

        log("Started P2P File Share as: " + peerName);
        log("Listening on port: " + fileTransferPort);
        log("Default save folder: " + defaultSaveDirectory.getAbsolutePath());
    }

    private void changeSaveDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setCurrentDirectory(defaultSaveDirectory);
        chooser.setDialogTitle("Select Default Save Folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);

        if (chooser.showDialog(this, "Select Folder") == JFileChooser.APPROVE_OPTION) {
            defaultSaveDirectory = chooser.getSelectedFile();
            log("Save folder changed to: " + defaultSaveDirectory.getAbsolutePath());
            JOptionPane.showMessageDialog(this,
                    "Files will now be saved to:\n" + defaultSaveDirectory.getAbsolutePath(),
                    "Folder Changed", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private void log(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append("[" + new java.text.SimpleDateFormat("HH:mm:ss").format(new Date()) + "] " + msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void startDiscoveryListener() {
        executor.submit(() -> {
            try (DatagramSocket socket = new DatagramSocket(null)) {
                socket.setReuseAddress(true);
                socket.bind(new InetSocketAddress(DISCOVERY_PORT));
                socket.setBroadcast(true);
                byte[] buffer = new byte[1024];

                log("Discovery listener started on port " + DISCOVERY_PORT);

                while (true) {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);

                    String msg = new String(packet.getData(), 0, packet.getLength());
                    InetAddress addr = packet.getAddress();

                    if (msg.startsWith(DISCOVERY_MSG)) {
                        String[] parts = msg.split(":");
                        if (parts.length >= 3) {
                            String remoteName = parts[1];
                            int remotePort = Integer.parseInt(parts[2]);

                            if (!remoteName.equals(peerName)) {
                                // Send response
                                String response = DISCOVERY_RESPONSE + ":" + peerName + ":" + fileTransferPort;
                                byte[] responseData = response.getBytes();
                                DatagramPacket responsePacket = new DatagramPacket(
                                        responseData, responseData.length, addr, DISCOVERY_PORT);
                                socket.send(responsePacket);

                                addPeer(remoteName, addr, remotePort);
                            }
                        }
                    } else if (msg.startsWith(DISCOVERY_RESPONSE)) {
                        String[] parts = msg.split(":");
                        if (parts.length >= 3) {
                            String remoteName = parts[1];
                            int remotePort = Integer.parseInt(parts[2]);

                            if (!remoteName.equals(peerName)) {
                                addPeer(remoteName, addr, remotePort);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                log("Discovery error: " + e.getMessage());
            }
        });
    }

    private void broadcastPresence() {
        executor.submit(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.setBroadcast(true);
                String msg = DISCOVERY_MSG + ":" + peerName + ":" + fileTransferPort;
                byte[] data = msg.getBytes();

                // Broadcast to subnet
                DatagramPacket packet = new DatagramPacket(
                        data, data.length,
                        InetAddress.getByName("255.255.255.255"),
                        DISCOVERY_PORT);
                socket.send(packet);
            } catch (Exception e) {
                // Silent fail for broadcast
            }
        });
    }

    private void addPeer(String name, InetAddress addr, int port) {
        String key = name;
        if (!peers.containsKey(key)) {
            peers.put(key, new PeerInfo(addr, port));
            SwingUtilities.invokeLater(() -> {
                if (!peerListModel.contains(key)) {
                    peerListModel.addElement(key);
                    log("New peer discovered: " + name + " (" + addr.getHostAddress() + ":" + port + ")");
                }
            });
        }
    }

    private void startFileServer() {
        executor.submit(() -> {
            try {
                // Use port 0 to get any available port
                fileServer = new ServerSocket(0);
                fileTransferPort = fileServer.getLocalPort();
                log("File server started on port " + fileTransferPort);

                while (true) {
                    Socket client = fileServer.accept();
                    executor.submit(() -> handleFileReceive(client));
                }
            } catch (Exception e) {
                log("File server error: " + e.getMessage());
            }
        });

        // Wait a bit for server to start
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {}
    }

    private void handleFileReceive(Socket socket) {
        try (DataInputStream dis = new DataInputStream(socket.getInputStream())) {
            String senderName = dis.readUTF();
            String fileName = dis.readUTF();
            long fileSize = dis.readLong();

            log("Receiving file '" + fileName + "' (" + fileSize + " bytes) from " + senderName);

            // Show options: Auto-save, Choose location, or Reject
            String[] options = {"Auto-Save", "Choose Location", "Reject"};
            int choice = JOptionPane.showOptionDialog(this,
                    "Incoming file: " + fileName + " (" + fileSize + " bytes)\n" +
                            "From: " + senderName + "\n\n" +
                            "Auto-Save location: " + defaultSaveDirectory.getAbsolutePath(),
                    "Incoming File",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    options,
                    options[0]);

            File saveFile = null;

            if (choice == 0) {
                // Auto-save to default directory
                if (!defaultSaveDirectory.exists()) {
                    defaultSaveDirectory.mkdirs();
                }
                saveFile = new File(defaultSaveDirectory, fileName);

                // Handle duplicate filenames
                int counter = 1;
                String baseName = fileName;
                String extension = "";
                int dotIndex = fileName.lastIndexOf('.');
                if (dotIndex > 0) {
                    baseName = fileName.substring(0, dotIndex);
                    extension = fileName.substring(dotIndex);
                }

                while (saveFile.exists()) {
                    saveFile = new File(defaultSaveDirectory, baseName + "(" + counter + ")" + extension);
                    counter++;
                }

            } else if (choice == 1) {
                // Choose custom location
                JFileChooser chooser = new JFileChooser();
                chooser.setCurrentDirectory(defaultSaveDirectory);
                chooser.setSelectedFile(new File(fileName));

                if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                    saveFile = chooser.getSelectedFile();
                } else {
                    log("File receive cancelled by user");
                    return;
                }
            } else {
                // Rejected
                log("File receive rejected by user");
                return;
            }

            // Save the file
            if (saveFile != null) {
                try (FileOutputStream fos = new FileOutputStream(saveFile)) {
                    byte[] buffer = new byte[4096];
                    long remaining = fileSize;

                    while (remaining > 0) {
                        int read = dis.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                        if (read == -1) break;
                        fos.write(buffer, 0, read);
                        remaining -= read;
                    }

                    log("File received successfully: " + saveFile.getAbsolutePath());
                    JOptionPane.showMessageDialog(this,
                            "File received from " + senderName + "\n" +
                                    "Saved to: " + saveFile.getAbsolutePath(),
                            "File Received", JOptionPane.INFORMATION_MESSAGE);
                }
            }

        } catch (Exception e) {
            log("Error receiving file: " + e.getMessage());
        } finally {
            try { socket.close(); } catch (Exception e) {}
        }
    }

    private void sendFile(String peerName) {
        if (peerName == null || peerName.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please select a peer first!", "No Peer Selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }

        File file = chooser.getSelectedFile();
        PeerInfo peerInfo = peers.get(peerName);

        if (peerInfo == null) {
            JOptionPane.showMessageDialog(this, "Peer not found!", "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        executor.submit(() -> {
            try (Socket socket = new Socket(peerInfo.address, peerInfo.port);
                 DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                 FileInputStream fis = new FileInputStream(file)) {

                log("Sending file '" + file.getName() + "' to " + peerName);

                dos.writeUTF(this.peerName);
                dos.writeUTF(file.getName());
                dos.writeLong(file.length());

                byte[] buffer = new byte[4096];
                int read;
                while ((read = fis.read(buffer)) != -1) {
                    dos.write(buffer, 0, read);
                }
                dos.flush();

                log("File sent successfully to " + peerName);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this,
                                "File sent successfully to " + peerName,
                                "Success", JOptionPane.INFORMATION_MESSAGE));

            } catch (Exception e) {
                log("Error sending file: " + e.getMessage());
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this,
                                "Error sending file: " + e.getMessage(),
                                "Error", JOptionPane.ERROR_MESSAGE));
            }
        });
    }

    public static void main(String[] args) {
        String name = JOptionPane.showInputDialog("Enter your name:");
        if (name == null || name.trim().isEmpty()) {
            name = "User_" + new Random().nextInt(1000);
        }

        final String peerName = name.trim();
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception e) {}

            P2PFileShare app = new P2PFileShare(peerName);
            app.setVisible(true);
        });
    }
}
