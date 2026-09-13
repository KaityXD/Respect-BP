package kat.respect.b2.injector;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Launcher & Injector UI for attaching the Respect client into an active Minecraft instance.
 */
public final class RespectInjector {

    public record ProcessTarget(String id, String displayName) {
        @Override
        public String toString() {
            return "[" + id + "] " + displayName;
        }
    }

    public static void main(String[] args) {
        String cliPid = null;
        boolean forceCli = false;

        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--pid") && i + 1 < args.length) {
                cliPid = args[++i];
                forceCli = true;
            } else if (args[i].equals("--cli") || args[i].equals("-c")) {
                forceCli = true;
            }
        }

        if (forceCli || GraphicsEnvironment.isHeadless()) {
            runCli(cliPid);
        } else {
            SwingUtilities.invokeLater(RespectInjector::createAndShowGui);
        }
    }

    public static void runCli(String explicitPid) {
        System.out.println("=========================================");
        System.out.println("       Respect v2 Dynamic Injector       ");
        System.out.println("=========================================");

        String targetPid = explicitPid;
        if (targetPid == null) {
            System.out.println("[Injector] Scanning for running Minecraft processes...");
            List<ProcessTarget> targets = listMinecraftProcesses();
            if (targets.isEmpty()) {
                System.err.println("[Injector] Error: No running Minecraft instances found!");
                System.err.println("[Injector] Tip: Pass --pid <pid> to target a specific process ID.");
                System.exit(1);
            }
            targetPid = targets.get(0).id();
            System.out.println("[Injector] Found target: " + targets.get(0));
        }

        try {
            inject(targetPid);
            System.out.println("[Injector] SUCCESS: Respect client injected into PID " + targetPid + "!");
        } catch (Throwable t) {
            System.err.println("[Injector] FAILED to inject into PID " + targetPid + ": " + t.getMessage());
            t.printStackTrace();
            System.exit(1);
        }
    }

    public static void inject(String pid) throws Exception {
        File selfJar = new File(RespectInjector.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String jarPath = selfJar.getAbsolutePath();

        Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
        Method attach = vmClass.getMethod("attach", String.class);
        Object vm = attach.invoke(null, pid);

        try {
            Method loadAgent = vm.getClass().getMethod("loadAgent", String.class);
            loadAgent.invoke(vm, jarPath);
        } finally {
            try {
                Method detach = vm.getClass().getMethod("detach");
                detach.invoke(vm);
            } catch (Throwable ignored) {}
        }
    }

    public static List<ProcessTarget> listMinecraftProcesses() {
        List<ProcessTarget> list = new ArrayList<>();
        try {
            Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
            Method listMethod = vmClass.getMethod("list");
            List<?> descriptors = (List<?>) listMethod.invoke(null);

            for (Object d : descriptors) {
                Method idMethod = d.getClass().getMethod("id");
                Method displayMethod = d.getClass().getMethod("displayName");

                String id = (String) idMethod.invoke(d);
                String display = (String) displayMethod.invoke(d);
                if (display == null) display = "";

                String lower = display.toLowerCase();
                if (lower.contains("minecraft")
                        || lower.contains("fabricmc")
                        || lower.contains("net.minecraft.client.main")
                        || lower.contains("net.fabricmc.devlaunchinjector")
                        || lower.contains("lunar")
                        || lower.contains("feather")
                        || lower.contains("prismlauncher")) {
                    list.add(new ProcessTarget(id, display));
                }
            }
        } catch (Throwable t) {
            System.err.println("[Injector] Warning while scanning JVMs: " + t);
        }
        return list;
    }

    private static void createAndShowGui() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Throwable ignored) {}

        JFrame frame = new JFrame("Respect v2 Injector");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(480, 280);
        frame.setResizable(false);
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(new Color(20, 20, 24));
        root.setBorder(new EmptyBorder(16, 16, 16, 16));

        // Header
        JLabel title = new JLabel("Respect v2 Client Injector", SwingConstants.CENTER);
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(new Color(230, 230, 240));
        root.add(title, BorderLayout.NORTH);

        // Center: Process Selector
        JPanel centerPanel = new JPanel(new BorderLayout(6, 6));
        centerPanel.setOpaque(false);

        JLabel selectLabel = new JLabel("Detected Minecraft Instances:");
        selectLabel.setForeground(new Color(160, 160, 180));
        centerPanel.add(selectLabel, BorderLayout.NORTH);

        DefaultComboBoxModel<ProcessTarget> comboModel = new DefaultComboBoxModel<>();
        JComboBox<ProcessTarget> processCombo = new JComboBox<>(comboModel);
        processCombo.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        centerPanel.add(processCombo, BorderLayout.CENTER);

        JLabel statusLabel = new JLabel("Ready to inject.", SwingConstants.CENTER);
        statusLabel.setForeground(new Color(120, 210, 140));
        statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        centerPanel.add(statusLabel, BorderLayout.SOUTH);

        root.add(centerPanel, BorderLayout.CENTER);

        // South: Action Buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 0));
        buttonPanel.setOpaque(false);

        JButton refreshBtn = new JButton("Refresh");
        refreshBtn.setFocusPainted(false);
        refreshBtn.setBackground(new Color(40, 40, 50));
        refreshBtn.setForeground(Color.WHITE);

        JButton injectBtn = new JButton("Inject Respect");
        injectBtn.setFocusPainted(false);
        injectBtn.setBackground(new Color(90, 50, 180));
        injectBtn.setForeground(Color.WHITE);
        injectBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        injectBtn.setPreferredSize(new Dimension(160, 38));

        Runnable refreshList = () -> {
            comboModel.removeAllElements();
            List<ProcessTarget> targets = listMinecraftProcesses();
            for (ProcessTarget t : targets) {
                comboModel.addElement(t);
            }
            if (targets.isEmpty()) {
                statusLabel.setText("No Minecraft processes detected.");
                statusLabel.setForeground(new Color(230, 100, 100));
                injectBtn.setEnabled(false);
            } else {
                statusLabel.setText(targets.size() + " Minecraft instance(s) found.");
                statusLabel.setForeground(new Color(120, 210, 140));
                injectBtn.setEnabled(true);
            }
        };

        refreshBtn.addActionListener(e -> refreshList.run());

        injectBtn.addActionListener(e -> {
            ProcessTarget selected = (ProcessTarget) processCombo.getSelectedItem();
            if (selected == null) return;

            injectBtn.setEnabled(false);
            statusLabel.setText("Injecting into PID " + selected.id() + "...");
            statusLabel.setForeground(new Color(240, 200, 80));

            SwingWorker<Void, Void> worker = new SwingWorker<>() {
                @Override
                protected Void doInBackground() throws Exception {
                    inject(selected.id());
                    return null;
                }

                @Override
                protected void done() {
                    try {
                        get();
                        statusLabel.setText("Successfully injected into " + selected.id() + "!");
                        statusLabel.setForeground(new Color(90, 230, 120));
                    } catch (Throwable ex) {
                        statusLabel.setText("Injection failed: " + ex.getCause().getMessage());
                        statusLabel.setForeground(new Color(240, 80, 80));
                    } finally {
                        injectBtn.setEnabled(true);
                    }
                }
            };
            worker.execute();
        });

        buttonPanel.add(refreshBtn);
        buttonPanel.add(injectBtn);
        root.add(buttonPanel, BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.setVisible(true);

        refreshList.run();
    }
}
