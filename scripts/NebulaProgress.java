import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicProgressBarUI;

/** A separate JVM keeps the preview out of the captured framebuffer. */
public final class NebulaProgress {
    private static final Color PAPER = new Color(0x141719);
    private static final Color MUTED = new Color(0xB7C2C5);
    private static final Color ACCENT = new Color(0x88DEC6);
    private final JFrame window = new JFrame("Nebula   /   Homecoming");
    private final JLabel phase = label("Starting", 21, Color.WHITE);
    private final JLabel percent = label("", 21, ACCENT);
    private final JLabel device = label("Waiting for OpenGL", 14, MUTED);
    private final JLabel frames = label("", 15, Color.WHITE);
    private final JLabel speed = label("", 15, Color.WHITE);
    private final JLabel eta = label("", 15, Color.WHITE);
    private final JLabel elapsed = label("", 14, MUTED);
    private final JProgressBar bar = new JProgressBar();
    private final long start = System.nanoTime();
    private final Timer clock = new Timer(1000, e -> elapsed.setText("Elapsed  " + duration((System.nanoTime() - start) / 1_000_000_000L)));

    private static JLabel label(String text, int size, Color color) {
        JLabel result = new JLabel(text);
        result.setForeground(color);
        result.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, size));
        return result;
    }

    private static JPanel row(JLabel left, JLabel right) {
        JPanel panel = new JPanel(new BorderLayout(15, 0));
        panel.setOpaque(false);
        panel.add(left, BorderLayout.CENTER);
        panel.add(right, BorderLayout.EAST);
        return panel;
    }

    private static String duration(long seconds) {
        return "%02d:%02d:%02d".formatted(seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private NebulaProgress(String format) {
        JPanel panel = new JPanel(new GridLayout(5, 1, 0, 12));
        panel.setBackground(PAPER);
        panel.setBorder(BorderFactory.createEmptyBorder(20, 26, 22, 26));
        panel.add(row(label("NEBULA     /     HOMECOMING", 14, ACCENT), label(format, 14, MUTED)));
        panel.add(row(phase, percent));
        bar.setUI(new BasicProgressBarUI());
        bar.setBackground(new Color(0x30383A));
        bar.setForeground(ACCENT);
        bar.setBorderPainted(false);
        bar.setIndeterminate(true);
        panel.add(bar);
        JPanel stats = row(speed, eta);
        stats.add(frames, BorderLayout.WEST);
        speed.setHorizontalAlignment(JLabel.CENTER);
        panel.add(stats);
        panel.add(row(device, elapsed));
        window.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        window.setContentPane(panel);
        window.setSize(620, 264);
        window.setMinimumSize(window.getSize());
        window.setLocationByPlatform(true);
        window.setVisible(true);
        clock.start();
    }

    private void accept(String[] fields) {
        int count = Integer.parseInt(fields[1]);
        int total = Integer.parseInt(fields[2]);
        long remaining = Long.parseLong(fields[4]);
        boolean done = fields[0].equals("Complete");
        boolean failed = fields[0].startsWith("Failed");
        phase.setText(fields[0]);
        if (!fields[5].isBlank()) device.setText(fields[5]);
        bar.setIndeterminate(!done && !failed && count == 0);
        bar.setMaximum(Math.max(total, 1));
        bar.setValue(done ? bar.getMaximum() : count);
        if (failed) bar.setForeground(new Color(0xF19778));
        percent.setText(total == 0 ? "" : count * 100 / total + "%");
        frames.setText(total == 0 ? "" : count + " / " + total + " frames");
        speed.setText(count < 2 ? "" : fields[3] + " frames/s");
        eta.setText(remaining < 0 ? "" : "Frame ETA  " + duration(remaining));
    }

    public static void main(String[] args) throws Exception {
        NebulaProgress[] panel = new NebulaProgress[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = new NebulaProgress(args[0]));
        try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = input.readLine()) != null) {
                String[] fields = line.split("\t", -1);
                if (fields.length == 6) SwingUtilities.invokeLater(() -> panel[0].accept(fields));
            }
        } finally {
            SwingUtilities.invokeLater(() -> {
                panel[0].clock.stop();
                Timer close = new Timer(3500, e -> panel[0].window.dispose());
                close.setRepeats(false);
                close.start();
            });
        }
    }
}
