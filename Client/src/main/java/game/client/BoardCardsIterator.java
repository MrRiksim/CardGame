package game.client;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <b>Design pattern - Iterator (Concrete Iterator 3):</b> visits only cards
 * placed on the board (front and back field zones, left to right per row).
 * Backed by a {@link TreeMap} keyed by board slot order and navigated with
 * {@code higherKey}/{@code lowerKey}.
 */
public class BoardCardsIterator implements ClientCardIterator {

    private final TreeMap<Integer, ClientCard> boardSlots = new TreeMap<>();
    private Integer currentKey = null;

    BoardCardsIterator(
            List<ClientUnit> ownFront,
            List<ClientTrap> ownBack,
            List<ClientUnit> opponentFront,
            List<ClientTrap> opponentBackShown) {

        // Your zone 0 is rightmost, so (4 - zoneIndex) orders slots left-to-right.
        if (ownFront != null) {
            for (ClientUnit unit : ownFront) {
                boardSlots.put(4 - unit.zoneIndex(), unit);
            }
        }
        if (ownBack != null) {
            for (ClientTrap trap : ownBack) {
                boardSlots.put(10 + (4 - trap.zoneIndex()), trap);
            }
        }
        // Opponent's zone 0 is leftmost.
        if (opponentFront != null) {
            for (ClientUnit unit : opponentFront) {
                boardSlots.put(20 + unit.zoneIndex(), unit);
            }
        }
        if (opponentBackShown != null) {
            for (ClientTrap trap : opponentBackShown) {
                boardSlots.put(30 + trap.zoneIndex(), trap);
            }
        }
    }

    @Override
    public boolean isEmpty() {
        return boardSlots.isEmpty();
    }

    @Override
    public boolean hasNext() {
        return !boardSlots.isEmpty();
    }

    @Override
    public ClientCard next() {
        if (boardSlots.isEmpty()) {
            return null;
        }
        if (currentKey == null) {
            currentKey = boardSlots.firstKey();
        } else {
            Integer nextKey = boardSlots.higherKey(currentKey);
            currentKey = nextKey != null ? nextKey : boardSlots.firstKey();
        }
        return boardSlots.get(currentKey);
    }

    @Override
    public boolean hasPrevious() {
        return !boardSlots.isEmpty();
    }

    @Override
    public ClientCard previous() {
        if (boardSlots.isEmpty()) {
            return null;
        }
        if (currentKey == null) {
            currentKey = boardSlots.lastKey();
        } else {
            Integer prevKey = boardSlots.lowerKey(currentKey);
            currentKey = prevKey != null ? prevKey : boardSlots.lastKey();
        }
        return boardSlots.get(currentKey);
    }

    @Override
    public boolean seekTo(String cardId) {
        if (cardId == null) {
            return false;
        }
        for (Map.Entry<Integer, ClientCard> entry : boardSlots.entrySet()) {
            if (entry.getValue().id().equals(cardId)) {
                currentKey = entry.getKey();
                return true;
            }
        }
        return false;
    }

    @Override
    public int position() {
        if (currentKey == null) {
            return 0;
        }
        return boardSlots.headMap(currentKey, true).size();
    }

    @Override
    public int size() {
        return boardSlots.size();
    }
}
