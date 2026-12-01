package game.client;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

public class BoardPanel extends UiColleague implements ClientCardAggregate {

    /*
     * All of the geometry in this class is expressed in a fixed "design"
     * coordinate space (roughly the size the board looked good at
     * originally). paintComponent scales and centers that design onto
     * whatever size the panel actually is - see computeScale() - so every
     * drawing/hit-testing method below can keep pretending the panel is
     * exactly BASE_WIDTH x BASE_HEIGHT and never has to know the real size.
     */
    private static final int BASE_WIDTH = 760;
    private static final int BASE_HEIGHT = 900;

    /*
     * The five playable columns, shared by both players' front (unit) and
     * back (trap) rows.
     */
    private static final int ZONE_WIDTH = 82;
    private static final int ZONE_HEIGHT = 112;
    private static final int ZONE_GAP = 10;
    private static final int FIELD_LEFT = 140;

    /*
     * Opponent: back row (hidden traps, farthest from the divider) then
     * front row (units, closest to the divider). Player is the mirror
     * image, closest to their own hand at the bottom.
     */
    private static final int OPPONENT_BACK_Y = 150;
    private static final int OPPONENT_FRONT_Y = 275;
    private static final int PLAYER_FRONT_Y = 490;
    private static final int PLAYER_BACK_Y = 615;

    private static final int OPPONENT_HAND_Y = 25;
    private static final int PLAYER_HAND_Y = 780;

    /*
     * Cards drawn small enough to fit inside a field zone.
     */
    private static final int FIELD_CARD_WIDTH = 70;
    private static final int FIELD_CARD_HEIGHT = 100;

    /*
     * Cards drawn large enough to read their description.
     */
    private static final int HAND_CARD_WIDTH = 96;
    private static final int HAND_CARD_HEIGHT = 140;
    private static final int HAND_GAP = 8;

    private static final int OPPONENT_HAND_CARD_WIDTH = 60;
    private static final int OPPONENT_HAND_CARD_HEIGHT = 86;
    private static final int OPPONENT_HAND_GAP = 6;

    private static final Color FRONT_ZONE_COLOR = new Color(210, 235, 210);
    private static final Color BACK_ZONE_COLOR = new Color(224, 214, 234);
    private static final Color CARD_BACK_COLOR = new Color(95, 55, 30);
    private static final Color GRAVEYARD_GRAY = new Color(155, 155, 155);

    private List<ClientCard> ownHand = new ArrayList<>();
    private List<ClientUnit> ownFront = new ArrayList<>();
    private List<ClientUnit> opponentFront = new ArrayList<>();
    private List<ClientTrap> ownBack = new ArrayList<>();
    private List<Integer> opponentBackZones = new ArrayList<>();
    private ClientCard ownGraveyardTop;
    private ClientCard opponentGraveyardTop;

    private int opponentHandCount = 0;

    /*
     * Spectator mode (see updateSpectatorState): player 1 is drawn where
     * "you" normally are and player 2 where the opponent is. Whatever the
     * server hid is drawn face-down, so these hold what can't fit in the
     * normal player fields: a hidden bottom hand (its size, or -1 when not
     * hidden), hidden bottom traps (occupied zones, or null), and a top hand
     * or trap row the server did show (null when hidden, as usual).
     */
    private boolean spectating = false;
    private int ownHandHiddenCount = -1;
    private List<Integer> ownBackZonesHidden;
    private List<ClientCard> opponentHandShown;
    private List<ClientTrap> opponentBackShown;

    private boolean yourTurn = false;
    private boolean gameOver = false;
    private Map<Integer, Integer> archerTargets = new HashMap<>();

    /*
     * Only ever a card currently in hand - played cards can't be re-dragged.
     */
    private ClientCard draggedCard;
    private int mouseX;
    private int mouseY;
    private boolean didDrag = false;
    private Set<ZoneRef> highlightedZones = new HashSet<>();
    private String selectedCardId;

    private final Consumer<PlayAction> playListener;


    public BoardPanel(Consumer<PlayAction> playListener) {
        this.playListener = playListener;

        setPreferredSize(new Dimension(BASE_WIDTH, BASE_HEIGHT));
        setBackground(new Color(235, 235, 235));
        setBorder(BorderFactory.createLineBorder(Color.BLACK, 2));


        MouseAdapter mouseAdapter = new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent e) {
                Point board = toBoardPoint(e.getX(), e.getY());


                didDrag = false;
                handleCardSelection(board.x, board.y);
                if (handleArcherClick(board.x, board.y)) {
                    return;
                }

                startDragging(board.x, board.y);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (draggedCard == null) {
                    return;
                }
                Point board = toBoardPoint(e.getX(), e.getY());
                didDrag = true;
                mouseX = board.x;
                mouseY = board.y;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                Point board = toBoardPoint(e.getX(), e.getY());
                finishDragging(board.x, board.y);
            }
        };

        addMouseListener(mouseAdapter);
        addMouseMotionListener(mouseAdapter);
    }

    private boolean handleArcherClick(int x, int y) {
        if (!yourTurn || gameOver) {
            return false;
        }

        for (ClientUnit unit : ownFront) {
            Rectangle zone =
                    getOwnZoneRectangle(unit.zoneIndex(), PLAYER_FRONT_Y);

            if (!unit.name().equals("Archer")
                    || !getFieldCardRectangle(zone).contains(x, y)) {
                continue;
            }

            String[] slots = {"1", "2", "3", "4", "5"};
            JComboBox<String> targetSelector = new JComboBox<>(slots);
            targetSelector.setSelectedIndex(archerTargets.getOrDefault(unit.zoneIndex(), -1));
            Object[] message = {
                    "Choose an enemy front slot (left to right):",
                    targetSelector,
                    "Undo reverses your latest archer target selection."
            };
            String[] actions = {"Select Target", "Undo Last Selection", "Cancel"};

            int action = JOptionPane.showOptionDialog(
                    this,
                    message,
                    "Archer target",
                    JOptionPane.DEFAULT_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    actions,
                    actions[0]
            );

            if (action == 0 && targetSelector.getSelectedIndex() >= 0) {
                playListener.accept(new PlayAction.ArcherTarget(
                        unit.id(), targetSelector.getSelectedIndex()
                ));
            } else if (action == 1) {
                playListener.accept(new PlayAction.UndoArcherTarget());
            }

            return true;
        }

        return false;
    }

    /*
     * How much the design is currently scaled up/down to fit the panel,
     * preserving its aspect ratio (the board is "letterboxed", not
     * stretched, so cards never look squashed).
     */
    private double computeScale() {
        double scaleX = getWidth() / (double) BASE_WIDTH;
        double scaleY = getHeight() / (double) BASE_HEIGHT;
        return Math.max(0.01, Math.min(scaleX, scaleY));
    }

    private double computeOffsetX(double scale) {
        return (getWidth() - BASE_WIDTH * scale) / 2.0;
    }

    private double computeOffsetY(double scale) {
        return (getHeight() - BASE_HEIGHT * scale) / 2.0;
    }

    /*
     * Converts a real mouse position into the design coordinate space, the
     * inverse of the transform paintComponent applies before drawing. Every
     * hit-testing method below works purely in design coordinates, so
     * mouse handling only ever needs this one conversion up front.
     */
    private Point toBoardPoint(int screenX, int screenY) {
        double scale = computeScale();
        int boardX = (int) Math.round((screenX - computeOffsetX(scale)) / scale);
        int boardY = (int) Math.round((screenY - computeOffsetY(scale)) / scale);
        return new Point(boardX, boardY);
    }

    public void updateState(
            List<ClientCard> ownHand,
            int opponentHandCount,
            List<ClientUnit> ownFront,
            List<ClientUnit> opponentFront,
            List<ClientTrap> ownBack,
            List<Integer> opponentBackZones,
            ClientCard ownGraveyardTop,
            ClientCard opponentGraveyardTop,
            boolean yourTurn,
            Map<Integer, Integer> archerTargets) {


        this.ownHand = new ArrayList<>(ownHand);
        this.opponentHandCount = opponentHandCount;
        this.ownFront = new ArrayList<>(ownFront);
        this.opponentFront = new ArrayList<>(opponentFront);
        this.ownBack = new ArrayList<>(ownBack);
        this.opponentBackZones = new ArrayList<>(opponentBackZones);
        this.ownGraveyardTop = ownGraveyardTop;
        this.opponentGraveyardTop = opponentGraveyardTop;
        this.yourTurn = yourTurn;
        this.archerTargets = new HashMap<>(archerTargets);
        clearSpectatorView();

        /*
         * Deliberately NOT clearing draggedCard here. A timed match's
         * clock broadcasts a fresh STATE once a second even when nothing
         * about the board actually changed (see Match's turn-clock
         * methods), and this method runs on every one of those - clearing
         * an in-progress drag here would yank the card back to the hand
         * mid-drag the instant a second ticks over. finishDragging already
         * clears it the moment a drop actually resolves, which is the
         * only time it truly needs to go; drawOwnHand below excludes the
         * dragged card from the hand by id, not by object identity, since
         * every state update rebuilds fresh card objects even when
         * nothing changed.
         */
        if (mediator != null) {
            mediator.notify(this, UiEvent.STATE_UPDATED, null);
        }
        repaint();
    }

    /*
     * A spectator never gets a turn, so nothing can be dragged and no Archer
     * dialog opens - both already check yourTurn.
     */
    public void updateSpectatorState(SpectatorState state) {
        spectating = true;
        yourTurn = false;
        draggedCard = null;
        archerTargets = new HashMap<>();

        ownFront = new ArrayList<>(state.player1Front());
        opponentFront = new ArrayList<>(state.player2Front());
        ownGraveyardTop = state.player1GraveyardTop();
        opponentGraveyardTop = state.player2GraveyardTop();

        boolean ownHandHidden = state.player1Hand() == null;
        ownHand = ownHandHidden ? new ArrayList<>() : new ArrayList<>(state.player1Hand());
        ownHandHiddenCount = ownHandHidden ? state.player1HandCount() : -1;

        boolean ownTrapsHidden = state.player1Back() == null;
        ownBack = ownTrapsHidden ? new ArrayList<>() : new ArrayList<>(state.player1Back());
        ownBackZonesHidden = ownTrapsHidden ? new ArrayList<>(state.player1BackZones()) : null;

        opponentHandCount = state.player2HandCount();
        opponentHandShown = state.player2Hand() == null ? null : new ArrayList<>(state.player2Hand());
        opponentBackZones = new ArrayList<>(state.player2BackZones());
        opponentBackShown = state.player2Back() == null ? null : new ArrayList<>(state.player2Back());

        if (mediator != null) {
            mediator.notify(this, UiEvent.STATE_UPDATED, null);
        }
        repaint();
    }

    private void clearSpectatorView() {
        spectating = false;
        ownHandHiddenCount = -1;
        ownBackZonesHidden = null;
        opponentHandShown = null;
        opponentBackShown = null;
    }

    public void resetGame() {
        clearSpectatorView();
        archerTargets.clear();
        ownHand = new ArrayList<>();
        ownFront = new ArrayList<>();
        opponentFront = new ArrayList<>();
        ownBack = new ArrayList<>();
        opponentBackZones = new ArrayList<>();
        opponentHandCount = 0;
        ownGraveyardTop = null;
        opponentGraveyardTop = null;
        yourTurn = false;
        gameOver = false;
        draggedCard = null;
        selectedCardId = null;
        highlightedZones.clear();
        repaint();
    }

    public void setGameOver() {
        archerTargets.clear();
        gameOver = true;
        yourTurn = false;
        draggedCard = null;
        repaint();
    }

    /*
     * ==========================================================
     * Dragging
     * ==========================================================
     */

    private void startDragging(int x, int y) {
        if (!yourTurn || gameOver) {
            return;
        }

        for (int i = 0; i < ownHand.size(); i++) {
            Rectangle rectangle = getHandCardRectangle(
                    i, ownHand.size(), HAND_CARD_WIDTH, HAND_CARD_HEIGHT, HAND_GAP, PLAYER_HAND_Y);

            if (rectangle.contains(x, y)) {
                draggedCard = ownHand.get(i);
                mouseX = x;
                mouseY = y;
                repaint();
                return;
            }
        }
    }

    private void finishDragging(int x, int y) {
        if (draggedCard == null) {
            return;
        }

        if (didDrag) {
            PlayAction action = resolveAction(x, y);
            if (action != null) {
                playListener.accept(action);
            }
        }

        didDrag = false;
        draggedCard = null;
        repaint();
    }

    /*
     * A drop is resolved in this order: a unit under the cursor means a
     * spell cast, or a rider attach if a unit is dropped on one of your own
     * units; an empty own front zone means a unit placement; an empty own
     * back zone means a trap placement; anything else only works for an
     * untargeted (SPECIAL) spell. Each branch also has to match what kind
     * of card is actually being dragged, or the drop is invalid.
     */
    private PlayAction resolveAction(int x, int y) {
        ClientUnit targetUnit = findUnitAt(x, y);
        if (targetUnit != null) {
            if (draggedCard instanceof ClientSpell spell) {
                return new PlayAction.SpellCast(spell.id(), targetUnit.id());
            }
            if (draggedCard instanceof ClientUnit unit && isOwnUnit(targetUnit)) {
                return new PlayAction.RiderAttach(unit.id(), targetUnit.id());
            }
            return null;
        }

        Integer emptyFrontZone = findEmptyOwnFrontZone(x, y);
        if (emptyFrontZone != null) {
            if (draggedCard instanceof ClientUnit unit) {
                return new PlayAction.UnitPlacement(unit.id(), emptyFrontZone);
            }
            // SPECIAL spells can be played on empty front field zones!
            if (draggedCard instanceof ClientSpell spell && spell.spellType() == SpellType.SPECIAL) {
                return new PlayAction.SpellCast(spell.id(), null);
            }
            return null;
        }

        Integer emptyBackZone = findEmptyOwnBackZone(x, y);
        if (emptyBackZone != null) {
            if (draggedCard instanceof ClientTrap trap) {
                return new PlayAction.TrapPlacement(trap.id(), emptyBackZone);
            }
            // SPECIAL spells can be played on empty back field zones!
            if (draggedCard instanceof ClientSpell spell && spell.spellType() == SpellType.SPECIAL) {
                return new PlayAction.SpellCast(spell.id(), null);
            }
            return null;
        }

        // SPECIAL spells targeting utility zones (e.g., Graveyard or Deck)
        if (draggedCard instanceof ClientSpell spell && spell.spellType() == SpellType.SPECIAL) {
            if (getPlayerUtilityRectangle(PLAYER_FRONT_Y).contains(x, y) || // Player Graveyard
                    getPlayerUtilityRectangle(PLAYER_BACK_Y).contains(x, y) || // Player Deck
                    getOpponentUtilityRectangle(OPPONENT_FRONT_Y).contains(x, y) || // Opponent Graveyard
                    getOpponentUtilityRectangle(OPPONENT_BACK_Y).contains(x, y)) {   // Opponent Deck
                return new PlayAction.SpellCast(spell.id(), null);
            }
        }

        // Dropping outside any valid game zone returns null -> card snaps back to hand!
        return null;
    }

    private ClientUnit findUnitAt(int x, int y) {
        for (ClientUnit unit : ownFront) {
            Rectangle zone = getOwnZoneRectangle(unit.zoneIndex(), PLAYER_FRONT_Y);
            if (getFieldCardRectangle(zone).contains(x, y)) {
                return unit;
            }
        }
        for (ClientUnit unit : opponentFront) {
            Rectangle zone = getOpponentZoneRectangle(unit.zoneIndex(), OPPONENT_FRONT_Y);
            if (getFieldCardRectangle(zone).contains(x, y)) {
                return unit;
            }
        }
        return null;
    }

    private boolean isOwnUnit(ClientUnit unit) {
        for (ClientUnit own : ownFront) {
            if (own.id().equals(unit.id())) {
                return true;
            }
        }
        return false;
    }

    private Integer findEmptyOwnFrontZone(int x, int y) {
        for (int zone = 0; zone < 5; zone++) {
            if (isZoneOccupied(ownFront, zone)) {
                continue;
            }
            if (getOwnZoneRectangle(zone, PLAYER_FRONT_Y).contains(x, y)) {
                return zone;
            }
        }
        return null;
    }

    private Integer findEmptyOwnBackZone(int x, int y) {
        for (int zone = 0; zone < 5; zone++) {
            if (isBackZoneOccupied(zone)) {
                continue;
            }
            if (getOwnZoneRectangle(zone, PLAYER_BACK_Y).contains(x, y)) {
                return zone;
            }
        }
        return null;
    }

    private boolean isZoneOccupied(List<ClientUnit> units, int zone) {
        for (ClientUnit unit : units) {
            if (unit.zoneIndex() == zone) {
                return true;
            }
        }
        return false;
    }

    private boolean isBackZoneOccupied(int zone) {
        for (ClientTrap trap : ownBack) {
            if (trap.zoneIndex() == zone) {
                return true;
            }
        }
        return false;
    }

    /*
     * ==========================================================
     * Painting
     * ==========================================================
     */

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);

        Graphics2D graphics = (Graphics2D) g.create();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        /*
         * Everything from here down is drawn in design coordinates
         * (0..BASE_WIDTH, 0..BASE_HEIGHT); this transform is what makes it
         * land in the right place, at the right size, on the real panel.
         */
        double scale = computeScale();
        graphics.translate(computeOffsetX(scale), computeOffsetY(scale));
        graphics.scale(scale, scale);

        drawBoard(graphics);
        drawOpponentHand(graphics);
        drawOwnHand(graphics);
        drawFrontZones(graphics);
        drawBackZones(graphics);
        drawGraveyards(graphics);
        drawHighlightedZones(graphics);
        drawSelectionRing(graphics);
        drawArcherTargets(graphics);


        if (draggedCard != null && didDrag) {
            Rectangle rectangle = new Rectangle(
                    mouseX - HAND_CARD_WIDTH / 2, mouseY - HAND_CARD_HEIGHT / 2,
                    HAND_CARD_WIDTH, HAND_CARD_HEIGHT);
            CardRenderer.draw(graphics, rectangle, draggedCard, true);
        }

        graphics.dispose();
    }

    private void drawArcherTargets(Graphics2D graphics) {
        Graphics2D arrows = (Graphics2D) graphics.create();
        arrows.setColor(new Color(210, 35, 35));
        arrows.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (ClientUnit unit : ownFront) {
            Integer targetSlot = archerTargets.get(unit.zoneIndex());
            if (!unit.name().equals("Archer") || targetSlot == null) {
                continue;
            }
            Rectangle source = getOwnZoneRectangle(unit.zoneIndex(), PLAYER_FRONT_Y);
            Rectangle target = getOpponentZoneRectangle(targetSlot, OPPONENT_FRONT_Y);
            int startX = source.x + source.width / 2;
            int startY = source.y + 5;
            int endX = target.x + target.width / 2;
            int endY = target.y + target.height - 5;
            arrows.drawLine(startX, startY, endX, endY);
            double angle = Math.atan2(endY - startY, endX - startX);
            int headLength = 14;
            Polygon head = new Polygon();
            head.addPoint(endX, endY);
            head.addPoint((int) Math.round(endX - headLength * Math.cos(angle - Math.PI / 6)),
                    (int) Math.round(endY - headLength * Math.sin(angle - Math.PI / 6)));
            head.addPoint((int) Math.round(endX - headLength * Math.cos(angle + Math.PI / 6)),
                    (int) Math.round(endY - headLength * Math.sin(angle + Math.PI / 6)));
            arrows.fillPolygon(head);
        }
        arrows.dispose();
    }

    private void drawGraveyards(Graphics2D graphics) {
        if (ownGraveyardTop != null) {
            drawGraveyardCard(graphics, getPlayerUtilityRectangle(PLAYER_FRONT_Y), ownGraveyardTop);
        }
        if (opponentGraveyardTop != null) {
            drawGraveyardCard(graphics, getOpponentUtilityRectangle(OPPONENT_FRONT_Y), opponentGraveyardTop);
        }
    }

    private void drawGraveyardCard(Graphics2D graphics, Rectangle zone, ClientCard card) {
        /* Repaint the box first - its GRAVEYARD label is wider than a card and would peek out. */
        graphics.setColor(GRAVEYARD_GRAY);
        graphics.fill(zone);
        graphics.setColor(Color.BLACK);
        graphics.draw(zone);

        CardRenderer.draw(graphics, getFieldCardRectangle(zone), card, false);
    }

    private void drawBoard(Graphics2D graphics) {
        for (int zone = 0; zone < 5; zone++) {
            drawZone(graphics, getOpponentZoneRectangle(zone, OPPONENT_BACK_Y), BACK_ZONE_COLOR);
            drawZone(graphics, getOpponentZoneRectangle(zone, OPPONENT_FRONT_Y), FRONT_ZONE_COLOR);
            drawZone(graphics, getOwnZoneRectangle(zone, PLAYER_FRONT_Y), FRONT_ZONE_COLOR);
            drawZone(graphics, getOwnZoneRectangle(zone, PLAYER_BACK_Y), BACK_ZONE_COLOR);
        }

        drawUtilityZone(graphics, getOpponentUtilityRectangle(OPPONENT_FRONT_Y), GRAVEYARD_GRAY, "GRAVEYARD");
        drawUtilityZone(graphics, getOpponentUtilityRectangle(OPPONENT_BACK_Y), CARD_BACK_COLOR, "DECK");
        drawUtilityZone(graphics, getPlayerUtilityRectangle(PLAYER_FRONT_Y), GRAVEYARD_GRAY, "GRAVEYARD");
        drawUtilityZone(graphics, getPlayerUtilityRectangle(PLAYER_BACK_Y), CARD_BACK_COLOR, "DECK");

        graphics.setColor(Color.BLACK);
        graphics.setStroke(new BasicStroke(2));
        graphics.drawLine(40, 400, BASE_WIDTH - 40, 400);

        graphics.setFont(new Font("Arial", Font.BOLD, 14));
        graphics.drawString(spectating ? "PLAYER 2" : "OPPONENT", 10, 120);
        graphics.drawString(spectating ? "PLAYER 1" : "YOU", 10, 770);
    }

    private void drawZone(Graphics2D graphics, Rectangle rectangle, Color color) {
        graphics.setColor(color);
        graphics.fill(rectangle);
        graphics.setColor(Color.GRAY);
        graphics.draw(rectangle);
    }

    private void drawUtilityZone(Graphics2D graphics, Rectangle rectangle, Color background, String text) {
        graphics.setColor(background);
        graphics.fill(rectangle);
        graphics.setColor(Color.BLACK);
        graphics.draw(rectangle);
        graphics.setColor(background == GRAVEYARD_GRAY ? Color.BLACK : Color.WHITE);
        graphics.setFont(new Font("Arial", Font.BOLD, 11));
        drawCenteredText(graphics, text, rectangle);
    }

    private void drawOpponentHand(Graphics2D graphics) {
        for (int i = 0; i < opponentHandCount; i++) {
            Rectangle rectangle = getHandCardRectangle(
                    i, opponentHandCount, OPPONENT_HAND_CARD_WIDTH, OPPONENT_HAND_CARD_HEIGHT,
                    OPPONENT_HAND_GAP, OPPONENT_HAND_Y);
            if (opponentHandShown != null && i < opponentHandShown.size()) {
                CardRenderer.draw(graphics, rectangle, opponentHandShown.get(i), false);
            } else {
                drawCardBack(graphics, rectangle);
            }
        }
    }

    private void drawOwnHand(Graphics2D graphics) {
        for (int i = 0; i < ownHandHiddenCount; i++) {
            drawCardBack(graphics, getHandCardRectangle(
                    i, ownHandHiddenCount, HAND_CARD_WIDTH, HAND_CARD_HEIGHT, HAND_GAP, PLAYER_HAND_Y));
        }

        for (int i = 0; i < ownHand.size(); i++) {
            ClientCard card = ownHand.get(i);

            /*
             * By id, not reference - updateState rebuilds the hand as
             * brand new card objects on every refresh, including the
             * once-a-second refreshes a timed match's clock triggers,
             * so draggedCard (captured back in startDragging) is never
             * literally the same object as anything in a later ownHand.
             */
            if (draggedCard != null && didDrag && card.id().equals(draggedCard.id())) {
                continue;
            }

            Rectangle rectangle = getHandCardRectangle(
                    i, ownHand.size(), HAND_CARD_WIDTH, HAND_CARD_HEIGHT, HAND_GAP, PLAYER_HAND_Y);
            CardRenderer.draw(graphics, rectangle, card, true);
        }
    }

    private void drawFrontZones(Graphics2D graphics) {
        for (ClientUnit unit : ownFront) {
            Rectangle zone = getOwnZoneRectangle(unit.zoneIndex(), PLAYER_FRONT_Y);
            CardRenderer.draw(graphics, getFieldCardRectangle(zone), unit, false);
        }
        for (ClientUnit unit : opponentFront) {
            Rectangle zone = getOpponentZoneRectangle(unit.zoneIndex(), OPPONENT_FRONT_Y);
            CardRenderer.draw(graphics, getFieldCardRectangle(zone), unit, false);
        }
    }

    private void drawBackZones(Graphics2D graphics) {
        for (ClientTrap trap : ownBack) {
            Rectangle zone = getOwnZoneRectangle(trap.zoneIndex(), PLAYER_BACK_Y);
            CardRenderer.draw(graphics, getFieldCardRectangle(zone), trap, false);
        }
        if (ownBackZonesHidden != null) {
            for (int zoneIndex : ownBackZonesHidden) {
                Rectangle zone = getOwnZoneRectangle(zoneIndex, PLAYER_BACK_Y);
                drawCardBack(graphics, getFieldCardRectangle(zone));
            }
        }

        if (opponentBackShown != null) {
            for (ClientTrap trap : opponentBackShown) {
                Rectangle zone = getOpponentZoneRectangle(trap.zoneIndex(), OPPONENT_BACK_Y);
                CardRenderer.draw(graphics, getFieldCardRectangle(zone), trap, false);
            }
            return;
        }
        for (int zoneIndex : opponentBackZones) {
            Rectangle zone = getOpponentZoneRectangle(zoneIndex, OPPONENT_BACK_Y);
            drawCardBack(graphics, getFieldCardRectangle(zone));
        }
    }

    private void drawCardBack(Graphics2D graphics, Rectangle rectangle) {
        graphics.setColor(CARD_BACK_COLOR);
        graphics.fill(rectangle);
        graphics.setColor(Color.WHITE);
        graphics.setFont(new Font("Arial", Font.BOLD, 10));
        drawCenteredText(graphics, "CARD", rectangle);
    }

    private void drawCenteredText(Graphics2D graphics, String text, Rectangle rectangle) {
        FontMetrics metrics = graphics.getFontMetrics();
        int x = rectangle.x + (rectangle.width - metrics.stringWidth(text)) / 2;
        int y = rectangle.y + (rectangle.height - metrics.getHeight()) / 2 + metrics.getAscent();
        graphics.drawString(text, x, y);
    }

    /*
     * ==========================================================
     * Geometry
     * ==========================================================
     */

    private Rectangle getOwnZoneRectangle(int zone, int y) {
        /*
         * Zone 0 sits closest to the player's own graveyard, on the right,
         * so zone 0 is rightmost and zone 4 is leftmost.
         */
        int x = FIELD_LEFT + (4 - zone) * (ZONE_WIDTH + ZONE_GAP);
        return new Rectangle(x, y, ZONE_WIDTH, ZONE_HEIGHT);
    }

    private Rectangle getOpponentZoneRectangle(int zone, int y) {
        /*
         * The opponent's graveyard is on the left from our perspective, so
         * their zone 0 is leftmost and zone 4 is rightmost.
         */
        int x = FIELD_LEFT + zone * (ZONE_WIDTH + ZONE_GAP);
        return new Rectangle(x, y, ZONE_WIDTH, ZONE_HEIGHT);
    }

    private Rectangle getPlayerUtilityRectangle(int y) {
        int x = FIELD_LEFT + 5 * (ZONE_WIDTH + ZONE_GAP) + 8;
        return new Rectangle(x, y, ZONE_WIDTH, ZONE_HEIGHT);
    }

    private Rectangle getOpponentUtilityRectangle(int y) {
        int x = FIELD_LEFT - ZONE_WIDTH - 8;
        return new Rectangle(x, y, ZONE_WIDTH, ZONE_HEIGHT);
    }

    private Rectangle getFieldCardRectangle(Rectangle zone) {
        int x = zone.x + (zone.width - FIELD_CARD_WIDTH) / 2;
        int y = zone.y + (zone.height - FIELD_CARD_HEIGHT) / 2;
        return new Rectangle(x, y, FIELD_CARD_WIDTH, FIELD_CARD_HEIGHT);
    }

    private Rectangle getHandCardRectangle(
            int index, int count, int cardWidth, int cardHeight, int gap, int y) {

        int totalWidth = count * cardWidth + Math.max(0, count - 1) * gap;
        int startX = (BASE_WIDTH - totalWidth) / 2;
        return new Rectangle(startX + index * (cardWidth + gap), y, cardWidth, cardHeight);
    }

    /*
     * ==========================================================
     * Mediator & Visitor support (Card selection & zone highlights)
     * ==========================================================
     */

    public void highlight(Set<ZoneRef> zones) {
        this.highlightedZones = zones == null ? new HashSet<>() : new HashSet<>(zones);
        repaint();
    }

    public void clearHighlight() {
        if (!this.highlightedZones.isEmpty()) {
            this.highlightedZones.clear();
            repaint();
        }
    }

    /*
     * ==========================================================
     * Iterator pattern - BoardPanel as the Aggregate
     * ==========================================================
     * The cards live in many separate lists and single fields; the iterators
     * get them handed over here, so nobody outside this class has to know.
     */

    @Override
    public ClientCardIterator createAllCardsIterator() {
        return new AllVisibleCardsIterator(
                ownHand, ownFront, ownBack, ownGraveyardTop,
                opponentFront, opponentBackShown, opponentHandShown, opponentGraveyardTop);
    }

    @Override
    public ClientCardIterator createHandCardsIterator() {
        return new HandCardsIterator(ownHand, opponentHandShown);
    }

    @Override
    public ClientCardIterator createBoardCardsIterator() {
        return new BoardCardsIterator(ownFront, ownBack, opponentFront, opponentBackShown);
    }

    /* Draws a ring around this card wherever it is on the board (null clears it). */
    public void setSelectedCard(String cardId) {
        this.selectedCardId = cardId;
        repaint();
    }

    private Rectangle findCardRectangle(String cardId) {
        for (int i = 0; i < ownHand.size(); i++) {
            if (ownHand.get(i).id().equals(cardId)) {
                return getHandCardRectangle(
                        i, ownHand.size(), HAND_CARD_WIDTH, HAND_CARD_HEIGHT, HAND_GAP, PLAYER_HAND_Y);
            }
        }
        if (opponentHandShown != null) {
            for (int i = 0; i < opponentHandShown.size(); i++) {
                if (opponentHandShown.get(i).id().equals(cardId)) {
                    return getHandCardRectangle(
                            i, opponentHandShown.size(), OPPONENT_HAND_CARD_WIDTH,
                            OPPONENT_HAND_CARD_HEIGHT, OPPONENT_HAND_GAP, OPPONENT_HAND_Y);
                }
            }
        }
        for (ClientUnit unit : ownFront) {
            if (unit.id().equals(cardId)) {
                return getFieldCardRectangle(getOwnZoneRectangle(unit.zoneIndex(), PLAYER_FRONT_Y));
            }
        }
        for (ClientUnit unit : opponentFront) {
            if (unit.id().equals(cardId)) {
                return getFieldCardRectangle(getOpponentZoneRectangle(unit.zoneIndex(), OPPONENT_FRONT_Y));
            }
        }
        for (ClientTrap trap : ownBack) {
            if (trap.id().equals(cardId)) {
                return getFieldCardRectangle(getOwnZoneRectangle(trap.zoneIndex(), PLAYER_BACK_Y));
            }
        }
        if (opponentBackShown != null) {
            for (ClientTrap trap : opponentBackShown) {
                if (trap.id().equals(cardId)) {
                    return getFieldCardRectangle(getOpponentZoneRectangle(trap.zoneIndex(), OPPONENT_BACK_Y));
                }
            }
        }
        if (ownGraveyardTop != null && ownGraveyardTop.id().equals(cardId)) {
            return getFieldCardRectangle(getPlayerUtilityRectangle(PLAYER_FRONT_Y));
        }
        if (opponentGraveyardTop != null && opponentGraveyardTop.id().equals(cardId)) {
            return getFieldCardRectangle(getOpponentUtilityRectangle(OPPONENT_FRONT_Y));
        }
        return null;
    }

    private void drawSelectionRing(Graphics2D graphics) {
        if (selectedCardId == null) {
            return;
        }
        // Don't ring the empty hand slot while that card is being dragged around.
        if (draggedCard != null && didDrag && draggedCard.id().equals(selectedCardId)) {
            return;
        }
        Rectangle rect = findCardRectangle(selectedCardId);
        if (rect == null) {
            return;
        }
        Graphics2D g2 = (Graphics2D) graphics.create();
        g2.setColor(new Color(255, 200, 0));
        g2.setStroke(new BasicStroke(4f));
        g2.drawRoundRect(rect.x - 4, rect.y - 4, rect.width + 8, rect.height + 8, 10, 10);
        g2.dispose();
    }

    public boolean isYourTurn() {
        return yourTurn && !gameOver;
    }

    public List<ClientUnit> getOwnFront() {
        return ownFront;
    }

    public List<ClientUnit> getOpponentFront() {
        return opponentFront;
    }

    public List<ClientTrap> getOwnBack() {
        return ownBack;
    }

    public boolean isInOwnHand(String cardId) {
        for (ClientCard card : ownHand) {
            if (card.id().equals(cardId)) {
                return true;
            }
        }
        return false;
    }

    public ClientCard findCardById(String cardId) {
        if (cardId == null) {
            return null;
        }
        for (ClientCard c : ownHand) {
            if (c.id().equals(cardId)) {
                return c;
            }
        }
        for (ClientUnit u : ownFront) {
            if (u.id().equals(cardId)) {
                return u;
            }
        }
        for (ClientUnit u : opponentFront) {
            if (u.id().equals(cardId)) {
                return u;
            }
        }
        for (ClientTrap t : ownBack) {
            if (t.id().equals(cardId)) {
                return t;
            }
        }
        if (opponentHandShown != null) {
            for (ClientCard c : opponentHandShown) {
                if (c.id().equals(cardId)) {
                    return c;
                }
            }
        }
        if (opponentBackShown != null) {
            for (ClientTrap t : opponentBackShown) {
                if (t.id().equals(cardId)) {
                    return t;
                }
            }
        }
        if (ownGraveyardTop != null && ownGraveyardTop.id().equals(cardId)) {
            return ownGraveyardTop;
        }
        if (opponentGraveyardTop != null && opponentGraveyardTop.id().equals(cardId)) {
            return opponentGraveyardTop;
        }
        return null;
    }

    private void handleCardSelection(int x, int y) {
        if (mediator == null) {
            return;
        }
        ClientCard clicked = findAnyCardAt(x, y);
        if (clicked != null) {
            mediator.notify(this, UiEvent.CARD_SELECTED, clicked);
        } else {
            mediator.notify(this, UiEvent.SELECTION_CLEARED, null);
        }
    }

    private ClientCard findAnyCardAt(int x, int y) {
        for (int i = 0; i < ownHand.size(); i++) {
            Rectangle rect = getHandCardRectangle(
                    i, ownHand.size(), HAND_CARD_WIDTH, HAND_CARD_HEIGHT, HAND_GAP, PLAYER_HAND_Y);
            if (rect.contains(x, y)) {
                return ownHand.get(i);
            }
        }
        if (opponentHandShown != null) {
            for (int i = 0; i < opponentHandShown.size(); i++) {
                Rectangle rect = getHandCardRectangle(
                        i, opponentHandShown.size(), OPPONENT_HAND_CARD_WIDTH,
                        OPPONENT_HAND_CARD_HEIGHT, OPPONENT_HAND_GAP, OPPONENT_HAND_Y);
                if (rect.contains(x, y)) {
                    return opponentHandShown.get(i);
                }
            }
        }
        ClientUnit unit = findUnitAt(x, y);
        if (unit != null) {
            return unit;
        }
        for (ClientTrap trap : ownBack) {
            Rectangle zone = getOwnZoneRectangle(trap.zoneIndex(), PLAYER_BACK_Y);
            if (getFieldCardRectangle(zone).contains(x, y)) {
                return trap;
            }
        }
        if (opponentBackShown != null) {
            for (ClientTrap trap : opponentBackShown) {
                Rectangle zone = getOpponentZoneRectangle(trap.zoneIndex(), OPPONENT_BACK_Y);
                if (getFieldCardRectangle(zone).contains(x, y)) {
                    return trap;
                }
            }
        }
        if (ownGraveyardTop != null
                && getPlayerUtilityRectangle(PLAYER_FRONT_Y).contains(x, y)) {
            return ownGraveyardTop;
        }
        if (opponentGraveyardTop != null
                && getOpponentUtilityRectangle(OPPONENT_FRONT_Y).contains(x, y)) {
            return opponentGraveyardTop;
        }
        return null;
    }

    private void drawHighlightedZones(Graphics2D graphics) {
        if (highlightedZones.isEmpty()) {
            return;
        }
        Graphics2D g2 = (Graphics2D) graphics.create();
        g2.setColor(new Color(40, 195, 70, 55));
        Color borderColor = new Color(30, 175, 55);
        Stroke borderStroke = new BasicStroke(3f);

        for (ZoneRef ref : highlightedZones) {
            Rectangle rect = switch (ref.row()) {
                case OWN_FRONT -> getOwnZoneRectangle(ref.index(), PLAYER_FRONT_Y);
                case OWN_BACK -> getOwnZoneRectangle(ref.index(), PLAYER_BACK_Y);
                case OPPONENT_FRONT -> getOpponentZoneRectangle(ref.index(), OPPONENT_FRONT_Y);
                case OWN_UTILITY -> getPlayerUtilityRectangle(
                        ref.index() == 0 ? PLAYER_FRONT_Y : PLAYER_BACK_Y);
                case OPPONENT_UTILITY -> getOpponentUtilityRectangle(
                        ref.index() == 0 ? OPPONENT_FRONT_Y : OPPONENT_BACK_Y);
            };
            g2.setColor(new Color(40, 195, 70, 45));
            g2.fill(rect);
            g2.setColor(borderColor);
            g2.setStroke(borderStroke);
            g2.draw(rect);
        }
        g2.dispose();
    }
}
