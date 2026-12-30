import 'dart:math';

import 'package:flutter/material.dart';
import 'theme.dart';

class ConsumptionPoint {
  final DateTime time;
  final double kwh;
  const ConsumptionPoint(this.time, this.kwh);
}

List<ConsumptionPoint> parseConsumptionPoints(List<Map<String, dynamic>> rows) {
  final points = <ConsumptionPoint>[];
  for (final row in rows) {
    final rawVal = row['consumptionKwh'];
    final numVal = rawVal is num ? rawVal.toDouble() : double.tryParse('$rawVal');
    final parsedDate = DateTime.tryParse('${row['intervalStartUtc']}');
    if (numVal != null && numVal.isFinite && numVal >= 0 && parsedDate != null) {
      points.add(ConsumptionPoint(parsedDate.toLocal(), numVal));
    }
  }
  points.sort((a, b) => a.time.compareTo(b.time));
  return points;
}

String _shortHour(DateTime dt) {
  String two(int n) => n.toString().padLeft(2, '0');
  return '${two(dt.hour)}h';
}

String _shortDateHour(DateTime dt) {
  String two(int n) => n.toString().padLeft(2, '0');
  return '${two(dt.day)}/${two(dt.month)} ${two(dt.hour)}h${two(dt.minute)}';
}

String _fmtKwh(double v) =>
    '${v.toStringAsFixed(v >= 10 ? 1 : 2).replaceAll('.', ',')} kWh';

/// Thermal-gradient vertical bar chart aligned with `frontend/app/page.tsx` (`ObservationsPlot`).
class ConsumptionBarChart extends StatefulWidget {
  final List<ConsumptionPoint> points;
  final double? forecastKwh;

  const ConsumptionBarChart({
    super.key,
    required this.points,
    this.forecastKwh,
  });

  @override
  State<ConsumptionBarChart> createState() => _ConsumptionBarChartState();
}

class _ConsumptionBarChartState extends State<ConsumptionBarChart> {
  int? selected;

  @override
  Widget build(BuildContext context) {
    final visible = widget.points.length > 20
        ? widget.points.sublist(widget.points.length - 20)
        : widget.points;
    if (visible.isEmpty) return const SizedBox.shrink();

    final maxObserved = visible.map((p) => p.kwh).reduce(max);
    final maxValue = max(
      0.1,
      max(maxObserved, widget.forecastKwh ?? 0.0) * 1.14,
    );
    final picked =
        selected != null && selected! < visible.length ? visible[selected!] : null;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 12,
          runSpacing: 6,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            const _LegendChip(
              color: EtColors.teal,
              label: 'Consommation mesurée',
            ),
            if (widget.forecastKwh != null)
              const _LegendChip(
                color: EtColors.warm,
                label: 'Estimation',
                dashed: true,
              ),
            if (picked != null)
              EtStatusPill(
                label: '${_shortDateHour(picked.time)} · ${_fmtKwh(picked.kwh)}',
                background: EtColors.tealSoft,
                foreground: EtColors.tealDeep,
              ),
          ],
        ),
        const SizedBox(height: 12),
        SizedBox(
          height: 138,
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SizedBox(
                width: 36,
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    Text(
                      maxValue.toStringAsFixed(1).replaceAll('.', ','),
                      style: const TextStyle(
                        fontSize: 10,
                        color: EtColors.subtle,
                        fontFeatures: [FontFeature.tabularFigures()],
                      ),
                    ),
                    Text(
                      (maxValue / 2).toStringAsFixed(1).replaceAll('.', ','),
                      style: const TextStyle(
                        fontSize: 10,
                        color: EtColors.subtle,
                        fontFeatures: [FontFeature.tabularFigures()],
                      ),
                    ),
                    const Text(
                      '0',
                      style: TextStyle(fontSize: 10, color: EtColors.subtle),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Stack(
                  children: [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _GridAndReferencePainter(
                          maxValue: maxValue,
                          referenceValue: widget.forecastKwh,
                        ),
                      ),
                    ),
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.end,
                      children: [
                        for (var i = 0; i < visible.length; i++)
                          Expanded(
                            child: GestureDetector(
                              behavior: HitTestBehavior.opaque,
                              onTap: () => setState(
                                () => selected = selected == i ? null : i,
                              ),
                              child: Align(
                                alignment: Alignment.bottomCenter,
                                child: LayoutBuilder(
                                  builder: (_, box) {
                                    final frac = (visible[i].kwh / maxValue)
                                        .clamp(0.04, 1.0);
                                    final isPicked = selected == i;
                                    return AnimatedContainer(
                                      duration: const Duration(
                                        milliseconds: 280,
                                      ),
                                      curve: Curves.easeOutCubic,
                                      width: min(box.maxWidth * 0.68, 16),
                                      height: max(4, box.maxHeight * frac),
                                      decoration: BoxDecoration(
                                        gradient: EtColors.thermalBarGradient,
                                        borderRadius:
                                            const BorderRadius.vertical(
                                              top: Radius.circular(5),
                                            ),
                                        border: isPicked
                                            ? Border.all(
                                                color: EtColors.ink,
                                                width: 1.5,
                                              )
                                            : null,
                                      ),
                                    );
                                  },
                                ),
                              ),
                            ),
                          ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 6),
        Padding(
          padding: const EdgeInsets.only(left: 44),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(
                _shortHour(visible.first.time),
                style: const TextStyle(fontSize: 10, color: EtColors.subtle),
              ),
              if (visible.length >= 4)
                Text(
                  _shortHour(visible[visible.length ~/ 3].time),
                  style: const TextStyle(fontSize: 10, color: EtColors.subtle),
                ),
              if (visible.length >= 4)
                Text(
                  _shortHour(visible[(visible.length * 2) ~/ 3].time),
                  style: const TextStyle(fontSize: 10, color: EtColors.subtle),
                ),
              Text(
                _shortHour(visible.last.time),
                style: const TextStyle(fontSize: 10, color: EtColors.subtle),
              ),
            ],
          ),
        ),
        const SizedBox(height: 6),
        Center(
          child: Text(
            '${visible.length} dernières mesures horaires · kWh par heure · touchez une barre pour le détail',
            style: const TextStyle(fontSize: 10.5, color: EtColors.subtle),
            textAlign: TextAlign.center,
          ),
        ),
      ],
    );
  }
}

/// Smooth area-line trend chart aligned with `frontend/app/page.tsx` (`ForecastPlot`).
class ConsumptionTrendChart extends StatelessWidget {
  final List<ConsumptionPoint> points;
  final double? predictedKwh;

  const ConsumptionTrendChart({
    super.key,
    required this.points,
    this.predictedKwh,
  });

  @override
  Widget build(BuildContext context) {
    final visible = points.length > 24
        ? points.sublist(points.length - 24)
        : points;
    if (visible.isEmpty) return const SizedBox.shrink();

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 14,
          runSpacing: 6,
          children: [
            const _LegendChip(
              color: EtColors.teal,
              label: 'Consommation mesurée',
            ),
            if (predictedKwh != null)
              const _LegendChip(
                color: EtColors.warm,
                label: 'Dernière estimation',
                dashed: true,
              ),
          ],
        ),
        const SizedBox(height: 12),
        SizedBox(
          height: 162,
          width: double.infinity,
          child: CustomPaint(
            painter: _TrendAreaPainter(
              points: visible,
              predictedKwh: predictedKwh,
            ),
          ),
        ),
        const SizedBox(height: 6),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Flexible(
              child: Text(
                _shortDateHour(visible.first.time),
                style: const TextStyle(fontSize: 10, color: EtColors.subtle),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
            if (visible.length >= 3) ...[
              const SizedBox(width: 6),
              Text(
                _shortHour(visible[visible.length ~/ 2].time),
                style: const TextStyle(fontSize: 10, color: EtColors.subtle),
              ),
            ],
            const SizedBox(width: 6),
            Flexible(
              child: Text(
                _shortDateHour(visible.last.time),
                style: const TextStyle(fontSize: 10, color: EtColors.subtle),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                textAlign: TextAlign.end,
              ),
            ),
          ],
        ),
      ],
    );
  }
}

class _LegendChip extends StatelessWidget {
  final Color color;
  final String label;
  final bool dashed;

  const _LegendChip({
    required this.color,
    required this.label,
    this.dashed = false,
  });

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Container(
        width: 14,
        height: dashed ? 2.5 : 3.5,
        decoration: BoxDecoration(
          color: color,
          borderRadius: BorderRadius.circular(4),
        ),
      ),
      const SizedBox(width: 6),
      Text(
        label,
        style: const TextStyle(
          fontSize: 11.5,
          fontWeight: FontWeight.w700,
          color: EtColors.muted,
        ),
      ),
    ],
  );
}

class _GridAndReferencePainter extends CustomPainter {
  final double maxValue;
  final double? referenceValue;

  _GridAndReferencePainter({required this.maxValue, this.referenceValue});

  @override
  void paint(Canvas canvas, Size size) {
    final gridPaint = Paint()
      ..color = const Color(0xFFE5EEF0)
      ..strokeWidth = 1;

    for (final frac in [0.0, 0.5, 1.0]) {
      final y = size.height * (1 - frac);
      canvas.drawLine(Offset(0, y), Offset(size.width, y), gridPaint);
    }

    if (referenceValue != null && referenceValue! >= 0) {
      final y = size.height * (1 - (referenceValue! / maxValue).clamp(0.0, 1.0));
      final refPaint = Paint()
        ..color = EtColors.warm
        ..strokeWidth = 1.8
        ..strokeCap = StrokeCap.round;
      const dash = 6.0;
      const gap = 4.0;
      for (double x = 0; x < size.width; x += dash + gap) {
        canvas.drawLine(
          Offset(x, y),
          Offset(min(x + dash, size.width), y),
          refPaint,
        );
      }
    }
  }

  @override
  bool shouldRepaint(covariant _GridAndReferencePainter old) =>
      old.maxValue != maxValue || old.referenceValue != referenceValue;
}

class _TrendAreaPainter extends CustomPainter {
  final List<ConsumptionPoint> points;
  final double? predictedKwh;

  _TrendAreaPainter({required this.points, this.predictedKwh});

  @override
  void paint(Canvas canvas, Size size) {
    const leftPad = 36.0;
    const topPad = 10.0;
    const bottomPad = 8.0;
    const rightPad = 12.0;
    final chartW = max(1.0, size.width - leftPad - rightPad);
    final chartH = max(1.0, size.height - topPad - bottomPad);

    final maxObserved = points.map((p) => p.kwh).reduce(max);
    final maxVal = max(0.1, max(maxObserved, predictedKwh ?? 0.0) * 1.16);

    double xOf(int i) => points.length == 1
        ? leftPad + chartW / 2
        : leftPad + (i / (points.length - 1)) * chartW;
    double yOf(double v) => topPad + chartH * (1 - (v / maxVal).clamp(0.0, 1.0));

    final gridPaint = Paint()
      ..color = const Color(0xFFE5EEF0)
      ..strokeWidth = 1;

    for (final frac in [0.0, 0.5, 1.0]) {
      final val = maxVal * frac;
      final y = yOf(val);
      const dash = 5.0;
      const gap = 4.0;
      for (double x = leftPad; x < size.width - rightPad; x += dash + gap) {
        canvas.drawLine(
          Offset(x, y),
          Offset(min(x + dash, size.width - rightPad), y),
          gridPaint,
        );
      }
      final tp = TextPainter(
        text: TextSpan(
          text: val.toStringAsFixed(1).replaceAll('.', ','),
          style: const TextStyle(fontSize: 10, color: EtColors.subtle),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      tp.paint(canvas, Offset(leftPad - tp.width - 6, y - tp.height / 2));
    }

    if (points.length >= 2) {
      final line = Path();
      final fill = Path();
      for (var i = 0; i < points.length; i++) {
        final pt = Offset(xOf(i), yOf(points[i].kwh));
        if (i == 0) {
          line.moveTo(pt.dx, pt.dy);
          fill.moveTo(pt.dx, topPad + chartH);
          fill.lineTo(pt.dx, pt.dy);
        } else {
          final prev = Offset(xOf(i - 1), yOf(points[i - 1].kwh));
          final midX = (prev.dx + pt.dx) / 2;
          line.cubicTo(midX, prev.dy, midX, pt.dy, pt.dx, pt.dy);
          fill.cubicTo(midX, prev.dy, midX, pt.dy, pt.dx, pt.dy);
        }
      }
      fill
        ..lineTo(xOf(points.length - 1), topPad + chartH)
        ..close();

      canvas.drawPath(
        fill,
        Paint()
          ..shader = LinearGradient(
            colors: [
              EtColors.teal.withValues(alpha: 0.22),
              EtColors.teal.withValues(alpha: 0.0),
            ],
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
          ).createShader(Rect.fromLTWH(leftPad, topPad, chartW, chartH)),
      );

      canvas.drawPath(
        line,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.8
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round
          ..shader = const LinearGradient(
            colors: [Color(0xFF049D97), Color(0xFF22B7A7)],
          ).createShader(Rect.fromLTWH(leftPad, topPad, chartW, chartH)),
      );
    }

    final dotFill = Paint()..color = EtColors.teal;
    final dotStroke = Paint()
      ..color = Colors.white
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.6;
    for (var i = 0; i < points.length; i++) {
      if (points.length <= 12 || i == 0 || i == points.length - 1 || i % 3 == 0) {
        final c = Offset(xOf(i), yOf(points[i].kwh));
        canvas.drawCircle(c, 3.2, dotFill);
        canvas.drawCircle(c, 3.2, dotStroke);
      }
    }

    if (predictedKwh != null && predictedKwh! >= 0) {
      final py = yOf(predictedKwh!);
      final warmPaint = Paint()
        ..color = EtColors.warm
        ..strokeWidth = 2.0
        ..strokeCap = StrokeCap.round;
      const dash = 6.0;
      const gap = 4.0;
      for (double x = leftPad; x < size.width - rightPad; x += dash + gap) {
        canvas.drawLine(
          Offset(x, py),
          Offset(min(x + dash, size.width - rightPad), py),
          warmPaint,
        );
      }
      final endPt = Offset(size.width - rightPad, py);
      canvas.drawCircle(endPt, 4.8, Paint()..color = EtColors.warmCoral);
      canvas.drawCircle(endPt, 4.8, dotStroke);
    }
  }

  @override
  bool shouldRepaint(covariant _TrendAreaPainter old) =>
      old.points != points || old.predictedKwh != predictedKwh;
}
