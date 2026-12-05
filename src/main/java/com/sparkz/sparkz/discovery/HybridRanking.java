package com.sparkz.sparkz.discovery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
class HybridRanking {
    record Weights(double skill, double rating, double availability, double collaborative) {
        static Weights from(List<Double> w) {
            if (w.size() != 4
                    || w.stream().anyMatch(x -> !Double.isFinite(x) || x < 0)
                    || Math.abs(w.stream().mapToDouble(Double::doubleValue).sum() - 1) > 1e-9)
                throw new IllegalArgumentException(
                        "Expected four nonnegative weights summing to one");
            return new Weights(w.get(0), w.get(1), w.get(2), w.get(3));
        }
    }

    record Score(
            double skill,
            double rating,
            double availability,
            double collaborative,
            double total,
            Double minutes) {}

    final Weights student, teacher;
    private final double prior, mass, target;

    HybridRanking(
            @Value("${sparkz.ranking.student:0.35,0.35,0.20,0.10}") List<Double> student,
            @Value("${sparkz.ranking.teacher:0.15,0.35,0.40,0.10}") List<Double> teacher,
            @Value("${sparkz.ranking.prior:3.5}") double prior,
            @Value("${sparkz.ranking.mass:5}") double mass,
            @Value("${sparkz.ranking.minutes:120}") double target) {
        this.student = Weights.from(student);
        this.teacher = Weights.from(teacher);
        if (!(prior >= 1
                && prior <= 5
                && mass > 0
                && target > 0
                && Double.isFinite(mass)
                && Double.isFinite(target)))
            throw new IllegalArgumentException("Invalid ranking parameters");
        this.prior = prior;
        this.mass = mass;
        this.target = target;
    }

    Score score(
            Weights weights,
            long matched,
            int goals,
            Double average,
            long count,
            Double minutes,
            double votes) {
        double s = goals == 0 ? 0 : (double) matched / goals;
        double adjusted = count == 0 ? prior : (count * average + mass * prior) / (count + mass);
        double r = (adjusted - 1) / 4;
        double a = minutes == null ? 0 : Math.min(1, minutes / target);
        return new Score(
                s,
                r,
                a,
                votes,
                s * weights.skill
                        + r * weights.rating
                        + a * weights.availability
                        + votes * weights.collaborative,
                minutes);
    }
}
