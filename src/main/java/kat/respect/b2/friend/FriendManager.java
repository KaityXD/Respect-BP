package kat.respect.b2.friend;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class FriendManager {
    public static final FriendManager INSTANCE = new FriendManager();

    private final Set<String> friends = ConcurrentHashMap.newKeySet();

    private FriendManager() {}

    public void addFriend(String name) {
        if (name != null && !name.trim().isEmpty()) {
            friends.add(name.toLowerCase().trim());
        }
    }

    public void removeFriend(String name) {
        if (name != null) {
            friends.remove(name.toLowerCase().trim());
        }
    }

    public boolean isFriend(String name) {
        if (name == null) return false;
        return friends.contains(name.toLowerCase().trim());
    }

    public boolean toggleFriend(String name) {
        if (isFriend(name)) {
            removeFriend(name);
            return false;
        } else {
            addFriend(name);
            return true;
        }
    }

    public void clear() {
        friends.clear();
    }

    public Set<String> getFriends() {
        return friends;
    }
}
