package com.hushhush.engine;

import java.util.List;

/**
 * How one case compares with one permitted SOP route. Produced only for a Completed case that has more than one
 * permitted route and does not exactly match any of them. Every permitted route is listed, so no route is
 * presented as the one the case followed.
 *
 * score = missing + foreign + (1 if there is any order inversion). It is a gap count, not a probability.
 * closest is true for every route that has the lowest score, so a tie shows more than one closest route.
 * inversions are pairs of the case's first-occurrence order that the route's sequence reverses.
 */
public record RouteAssessment(String route, List<MissingStep> missing, List<String> foreign,
                              List<OrderPair> inversions, int score, boolean closest) {
    public RouteAssessment {
        missing = missing == null ? List.of() : List.copyOf(missing);
        foreign = foreign == null ? List.of() : List.copyOf(foreign);
        inversions = inversions == null ? List.of() : List.copyOf(inversions);
    }

    /** A step the route lists that the case does not have, with the route's own control column. */
    public record MissingStep(String activity, String control) {}

    /** observedFirst appears before observedSecond in the case, but the route puts it after. */
    public record OrderPair(String observedFirst, String observedSecond) {}
}
