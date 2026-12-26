package org.t246osslab.easybuggy4sb.troubles;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.t246osslab.easybuggy4sb.controller.AbstractController;

/**
 * A tiny online shop that places an order and deducts points when the order button is pressed.
 *
 * <p>The order is processed on every POST, and nothing makes the operation idempotent (no one-time
 * token, no server-side de-duplication). The form also opts out of the global double-submit guard
 * with {@code data-allow-resubmit}, so double-clicking the order button sends the request twice and
 * the same order is placed - and the points charged - more than once. "Reset" restores the points so
 * the behavior can be reproduced again.
 *
 * <p>State (points balance and order history) is kept in the HTTP session, so each browser has its own.
 */
@Controller
public class DoubleSubmissionController extends AbstractController {

    private static final int INITIAL_POINTS = 1000;
    private static final int ITEM_PRICE = 300;
    private static final String ATTR_POINTS = "ds_points";
    private static final String ATTR_ORDERS = "ds_orders";

    @GetMapping("/doublesubmit")
    public ModelAndView doGet(ModelAndView mav, HttpServletRequest req, Locale locale) {
        setViewAndCommonObjects(mav, locale, "doublesubmit");
        render(mav, req.getSession(true), locale);
        return mav;
    }

    @PostMapping("/doublesubmit")
    public String order(HttpServletRequest req, RedirectAttributes redirectAttributes, Locale locale) {
        HttpSession session = req.getSession(true);
        int points = points(session);
        if (points < ITEM_PRICE) {
            redirectAttributes.addFlashAttribute("errmsg", msg.getMessage("msg.ds.insufficient", null, locale));
            return "redirect:/doublesubmit";
        }
        /* The order is placed and the points are charged here on every request, with nothing to stop
         * the same order from being submitted more than once. */
        points -= ITEM_PRICE;
        session.setAttribute(ATTR_POINTS, points);
        List<Order> orders = orders(session);
        orders.add(new Order(orders.size() + 1, msg.getMessage("label.ds.itemname", null, locale), ITEM_PRICE,
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date())));
        redirectAttributes.addFlashAttribute("msg", msg.getMessage("msg.ds.ordered", null, locale));
        return "redirect:/doublesubmit";
    }

    @GetMapping("/doublesubmit/reset")
    public String reset(HttpServletRequest req) {
        HttpSession session = req.getSession(true);
        session.removeAttribute(ATTR_POINTS);
        session.removeAttribute(ATTR_ORDERS);
        return "redirect:/doublesubmit";
    }

    private void render(ModelAndView mav, HttpSession session, Locale locale) {
        mav.addObject("itemName", msg.getMessage("label.ds.itemname", null, locale));
        mav.addObject("price", ITEM_PRICE);
        mav.addObject("points", points(session));
        mav.addObject("orders", orders(session));
    }

    private int points(HttpSession session) {
        Object value = session.getAttribute(ATTR_POINTS);
        if (value instanceof Integer) {
            return (Integer) value;
        }
        session.setAttribute(ATTR_POINTS, INITIAL_POINTS);
        return INITIAL_POINTS;
    }

    @SuppressWarnings("unchecked")
    private List<Order> orders(HttpSession session) {
        Object value = session.getAttribute(ATTR_ORDERS);
        if (value instanceof List) {
            return (List<Order>) value;
        }
        List<Order> list = new ArrayList<Order>();
        session.setAttribute(ATTR_ORDERS, list);
        return list;
    }

    public static class Order {
        private final int no;
        private final String item;
        private final int price;
        private final String datetime;

        public Order(int no, String item, int price, String datetime) {
            this.no = no;
            this.item = item;
            this.price = price;
            this.datetime = datetime;
        }

        public int getNo() {
            return no;
        }

        public String getItem() {
            return item;
        }

        public int getPrice() {
            return price;
        }

        public String getDatetime() {
            return datetime;
        }
    }
}
