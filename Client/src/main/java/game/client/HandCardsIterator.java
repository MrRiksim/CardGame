package game.client;

import java.util.List;

/**
 * <b>Design pattern - Iterator (Concrete Iterator 2):</b> visits only the cards
 * currently held in hand. Backed by a fixed-size {@code ClientCard[]} array so
 * callers traverse it through {@link ClientCardIterator} without touching the
 * array directly.
 */
public class HandCardsIterator implements ClientCardIterator {

    private final ClientCard[] handCards;
    private int index = -1;

    HandCardsIterator(List<ClientCard> ownHand, List<ClientCard> opponentHandShown) {
        int ownSize = ownHand == null ? 0 : ownHand.size();
        int oppSize = opponentHandShown == null ? 0 : opponentHandShown.size();
        this.handCards = new ClientCard[ownSize + oppSize];

        int pos = 0;
        if (ownHand != null) {
            for (ClientCard card : ownHand) {
                handCards[pos++] = card;
            }
        }
        if (opponentHandShown != null) {
            for (ClientCard card : opponentHandShown) {
                handCards[pos++] = card;
            }
        }
    }

    @Override
    public boolean isEmpty() {
        return handCards.length == 0;
    }

    @Override
    public boolean hasNext() {
        return handCards.length > 0;
    }

    @Override
    public ClientCard next() {
        if (handCards.length == 0) {
            return null;
        }
        index = (index + 1) % handCards.length;
        return handCards[index];
    }

    @Override
    public boolean hasPrevious() {
        return handCards.length > 0;
    }

    @Override
    public ClientCard previous() {
        if (handCards.length == 0) {
            return null;
        }
        index = index <= 0 ? handCards.length - 1 : index - 1;
        return handCards[index];
    }

    @Override
    public boolean seekTo(String cardId) {
        if (cardId == null) {
            return false;
        }
        for (int i = 0; i < handCards.length; i++) {
            if (handCards[i].id().equals(cardId)) {
                index = i;
                return true;
            }
        }
        return false;
    }

    @Override
    public int position() {
        return index + 1;
    }

    @Override
    public int size() {
        return handCards.length;
    }
}
