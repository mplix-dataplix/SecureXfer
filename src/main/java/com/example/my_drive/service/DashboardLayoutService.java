package com.example.my_drive.service;

import com.example.my_drive.dao.DashboardLayoutDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Where each dashboard card goes. Decision (Task 13): there is one layout for everyone, and a person who may
 * edit can also keep a layout of their own. Own layout first, then everyone's, then the default below.
 */
@Service
public class DashboardLayoutService {

    public static final List<Integer> WIDTHS = List.of(3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    private static final String EVERYONE = "0";
    private static final Logger log = LoggerFactory.getLogger(DashboardLayoutService.class);

    /** width is in twelfths of the page; refresh is in seconds. */
    public record Card(String id, String name, String title, int refresh, int position, int width, boolean visible, int height) { }

    private static final List<Card> DEFAULTS = List.of(
            card("w-users", "users", "People signed in", 30, 10, 4),
            card("w-transfers", "transfers", "Transfers", 30, 20, 4),
            card("w-locked", "locked", "Locked accounts", 60, 30, 4),
            card("w-health", "health", "System health", 10, 40, 4),
            card("w-versions", "versions", "Software versions", 0, 50, 4),
            card("w-customer", "customer", "Customers", 0, 60, 4),
            card("w-product", "product", "Product information", 0, 70, 12),
            card("w-trend", "trend", "Uploads per day", 0, 80, 6),
            card("w-volume", "volume", "Data uploaded (MB)", 0, 90, 6),
            card("w-recent", "recent", "Recent uploads", 60, 100, 7),
            card("w-top", "uploaders", "Top uploaders", 0, 110, 5));

    private final DashboardLayoutDAO dao;

    public DashboardLayoutService(DashboardLayoutDAO dao) {
        this.dao = dao;
    }

    private static Card card(String id, String name, String title, int refresh, int position, int width) {
        return new Card(id, name, title, refresh, position, width, true, 0);
    }

    /** All cards in order, hidden ones included. Never fails: without a saved layout you get the default. */
    public List<Card> cardsFor(String userId, boolean editor) {
        try {
            List<DashboardLayoutDAO.Row> rows = editor ? dao.find(userId) : List.of();
            if (rows.isEmpty()) rows = dao.find(EVERYONE);
            var saved = rows.stream().collect(Collectors.toMap(DashboardLayoutDAO.Row::widget, Function.identity()));
            return DEFAULTS.stream().map(d -> {
                var r = saved.get(d.name());
                return r == null ? d : new Card(d.id(), d.name(), d.title(), d.refresh(),
                        r.position(), r.width(), r.visible(), r.height());
            }).sorted(Comparator.comparingInt(Card::position)).toList();
        } catch (RuntimeException e) {
            log.error("Saved dashboard layout could not be read", e);
            return DEFAULTS;
        }
    }

    /** Only known cards and allowed widths are stored, whatever the request contains. */
    @Transactional
    public void save(String userId, boolean forEveryone, Map<String, String> form) {
        List<DashboardLayoutDAO.Row> rows = new ArrayList<>();
        for (Card d : DEFAULTS) {
            int width = number(form.get("width_" + d.name()), d.width());
            rows.add(new DashboardLayoutDAO.Row(d.name(),
                    Math.max(1, Math.min(999, number(form.get("position_" + d.name()), d.position()))),
                    WIDTHS.contains(width) ? width : d.width(),
                    form.containsKey("show_" + d.name()),
                    Math.max(0, Math.min(14, number(form.get("height_" + d.name()), 0)))));
        }
        String owner = forEveryone ? EVERYONE : userId;
        dao.delete(userId);          // saving for everyone also drops your own, so you see what you saved
        dao.delete(owner);
        rows.forEach(row -> dao.insert(owner, row));
    }

    /** "Mine" falls back to everyone's layout; "everyone" goes back to the default. */
    @Transactional
    public void reset(String userId, boolean forEveryone) {
        dao.delete(userId);
        if (forEveryone) dao.delete(EVERYONE);
    }

    private static int number(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (RuntimeException notANumber) {
            return fallback;
        }
    }
}