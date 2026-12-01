package game.client;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;

/**
 * <b>Design pattern - Mediator (Concrete Colleague 1):</b> side panel that
 * displays detailed card information in a table using {@link CardInfoVisitor}.
 */
public class CardInfoPanel extends UiColleague {

    private final JLabel titleLabel;
    private final DefaultTableModel tableModel;
    private final JTextArea descriptionArea;
    private final JPanel previewPanel;
    private final JButton clearButton;

    private ClientCard currentCard;

    public enum BrowseMode {
        ALL("All visible cards"),
        HAND("Hand cards only"),
        BOARD("Board cards only");

        private final String label;

        BrowseMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final JLabel positionLabel = new JLabel(" ", SwingConstants.CENTER);
    private final JComboBox<BrowseMode> browseModeBox = new JComboBox<>(BrowseMode.values());

    /*
     * Prev / Next buttons for the Iterator pattern. The panel itself doesn't
     * iterate - it only tells the mediator which way to go, and the mediator
     * asks the board for an iterator (see GameUiMediator.browse).
     */
    private JPanel buildBrowseRow() {
        JButton prevButton = new JButton("< Prev");
        JButton nextButton = new JButton("Next >");
        prevButton.setMargin(new java.awt.Insets(2, 6, 2, 6));
        nextButton.setMargin(new java.awt.Insets(2, 6, 2, 6));
        prevButton.addActionListener(e -> {
            if (mediator != null) {
                mediator.notify(this, UiEvent.PREVIOUS_CARD, null);
            }
        });
        nextButton.addActionListener(e -> {
            if (mediator != null) {
                mediator.notify(this, UiEvent.NEXT_CARD, null);
            }
        });
        browseModeBox.setFont(new Font("Arial", Font.PLAIN, 12));
        browseModeBox.addActionListener(e -> setPositionText(""));
        positionLabel.setFont(new Font("Arial", Font.PLAIN, 12));

        JPanel buttons = new JPanel(new BorderLayout(4, 0));
        buttons.setOpaque(false);
        buttons.add(prevButton, BorderLayout.WEST);
        buttons.add(positionLabel, BorderLayout.CENTER);
        buttons.add(nextButton, BorderLayout.EAST);

        JPanel row = new JPanel(new BorderLayout(0, 4));
        row.setOpaque(false);
        row.add(buttons, BorderLayout.NORTH);
        row.add(browseModeBox, BorderLayout.SOUTH);
        return row;
    }

    public BrowseMode getBrowseMode() {
        BrowseMode selected = (BrowseMode) browseModeBox.getSelectedItem();
        return selected != null ? selected : BrowseMode.ALL;
    }

    /* e.g. "3 / 12"; an empty string hides it. */
    public void setPositionText(String text) {
        positionLabel.setText(text == null || text.isEmpty() ? " " : text);
    }

    public CardInfoPanel() {
        super(new BorderLayout(8, 8));
        setPreferredSize(new Dimension(260, 0));
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 2, 0, 0, Color.DARK_GRAY),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        setBackground(new Color(245, 245, 242));

        titleLabel = new JLabel("Click any card to inspect", SwingConstants.CENTER);
        titleLabel.setFont(new Font("Arial", Font.BOLD, 15));

        previewPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (currentCard == null) {
                    return;
                }
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int cardW = 120;
                int cardH = 175;
                int x = (getWidth() - cardW) / 2;
                int y = (getHeight() - cardH) / 2;
                CardRenderer.draw(g2, new Rectangle(x, y, cardW, cardH), currentCard, true);
                g2.dispose();
            }
        };
        previewPanel.setPreferredSize(new Dimension(220, 190));
        previewPanel.setOpaque(false);

        JPanel topSection = new JPanel(new BorderLayout(4, 6));
        topSection.setOpaque(false);
        topSection.add(titleLabel, BorderLayout.NORTH);
        topSection.add(previewPanel, BorderLayout.CENTER);
        topSection.add(buildBrowseRow(), BorderLayout.SOUTH);

        tableModel = new DefaultTableModel(new String[]{"Attribute", "Value"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable table = new JTable(tableModel);
        table.setRowHeight(24);
        table.setFont(new Font("Arial", Font.PLAIN, 13));
        table.getTableHeader().setFont(new Font("Arial", Font.BOLD, 13));
        table.setFillsViewportHeight(true);

        JScrollPane scrollPane = new JScrollPane(table);

        descriptionArea = new JTextArea(4, 18);
        descriptionArea.setEditable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setFont(new Font("Arial", Font.ITALIC, 12));
        descriptionArea.setBackground(new Color(236, 234, 228));
        descriptionArea.setBorder(BorderFactory.createTitledBorder("Description"));

        clearButton = new JButton("Clear Selection");
        clearButton.setEnabled(false);
        clearButton.addActionListener(e -> {
            if (mediator != null) {
                mediator.notify(this, UiEvent.SELECTION_CLEARED, null);
            } else {
                clear();
            }
        });

        JPanel southSection = new JPanel(new BorderLayout(4, 6));
        southSection.setOpaque(false);
        southSection.add(descriptionArea, BorderLayout.CENTER);
        southSection.add(clearButton, BorderLayout.SOUTH);

        add(topSection, BorderLayout.NORTH);
        add(scrollPane, BorderLayout.CENTER);
        add(southSection, BorderLayout.SOUTH);
    }

    public void show(ClientCard card) {
        if (card == null) {
            clear();
            return;
        }
        this.currentCard = card;

        CardInfoVisitor visitor = new CardInfoVisitor();
        card.accept(visitor);

        titleLabel.setText(visitor.getTitle());
        tableModel.setRowCount(0);
        for (String[] row : visitor.getRows()) {
            tableModel.addRow(row);
        }
        descriptionArea.setText(visitor.getDescription().isEmpty()
                ? "No additional description."
                : visitor.getDescription());
        clearButton.setEnabled(true);
        previewPanel.repaint();
    }

    public void clear() {
        this.currentCard = null;
        titleLabel.setText("Click any card to inspect");
        tableModel.setRowCount(0);
        descriptionArea.setText("");
        clearButton.setEnabled(false);
        previewPanel.repaint();
    }
}
