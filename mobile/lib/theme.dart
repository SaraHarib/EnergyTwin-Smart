import 'package:flutter/material.dart';

/// EnergyTwin Smart — Thermal Gradients design tokens aligned with `frontend/`.
abstract final class EtColors {
  static const canvas = Color(0xFFF6FAFB);
  static const surface = Color(0xFFFFFFFF);
  static const surfaceSoft = Color(0xFFF4FBF9);
  static const border = Color(0xFFE3EDF0);
  static const borderSoft = Color(0xFFEAF2F4);

  static const ink = Color(0xFF163646);
  static const inkSecondary = Color(0xFF476977);
  static const muted = Color(0xFF6D8290);
  static const subtle = Color(0xFF8A9CA6);

  static const teal = Color(0xFF069F9A);
  static const tealBright = Color(0xFF22B7A7);
  static const tealDeep = Color(0xFF087F7D);
  static const tealSoft = Color(0xFFE4FBF7);
  static const tealBorder = Color(0xFFC5E9DF);
  static const liveDot = Color(0xFF10B4A9);

  static const warm = Color(0xFFFA9156);
  static const warmCoral = Color(0xFFF16A67);
  static const warmGold = Color(0xFFFFB353);
  static const warmSoft = Color(0xFFFFF1E7);
  static const warmInk = Color(0xFFCD7450);

  static const amberSoft = Color(0xFFFFF1DF);
  static const amberInk = Color(0xFFA06C30);

  static const indigo = Color(0xFF5185CC);
  static const indigoSoft = Color(0xFFEBF2FF);

  static const success = Color(0xFF15674F);
  static const successSoft = Color(0xFFEBF9F1);
  static const successBorder = Color(0xFFBDE6D1);

  static const error = Color(0xFF922B38);
  static const errorSoft = Color(0xFFFFF0F1);
  static const errorBorder = Color(0xFFF5CCD1);

  static const shadow = Color(0x12154558);

  static const primaryGradient = LinearGradient(
    colors: [Color(0xFF049D97), Color(0xFF22B7A7)],
    begin: Alignment.centerLeft,
    end: Alignment.centerRight,
  );

  static const heroGradient = LinearGradient(
    colors: [Color(0xFFFFFFFF), Color(0xFFF6FFFC), Color(0xFFFFF4EC)],
    stops: [0.0, 0.58, 1.0],
    begin: Alignment.topLeft,
    end: Alignment.bottomRight,
  );

  static const thermalBarGradient = LinearGradient(
    colors: [
      Color(0xFFFC8763),
      Color(0xFFFFD585),
      Color(0xFF31B9AD),
      Color(0xFF079EAC),
    ],
    stops: [0.0, 0.38, 0.74, 1.0],
    begin: Alignment.topCenter,
    end: Alignment.bottomCenter,
  );
}

ThemeData buildEnergyTwinTheme() {
  final scheme =
      ColorScheme.fromSeed(
        seedColor: EtColors.teal,
        brightness: Brightness.light,
      ).copyWith(
        primary: EtColors.teal,
        onPrimary: Colors.white,
        primaryContainer: EtColors.tealSoft,
        onPrimaryContainer: EtColors.ink,
        secondary: EtColors.warm,
        onSecondary: Colors.white,
        secondaryContainer: EtColors.warmSoft,
        onSecondaryContainer: EtColors.warmInk,
        surface: EtColors.surface,
        onSurface: EtColors.ink,
        outline: EtColors.border,
        error: EtColors.error,
      );

  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: EtColors.canvas,
    dividerColor: EtColors.border,
    textTheme: const TextTheme(
      headlineSmall: TextStyle(
        color: EtColors.ink,
        fontWeight: FontWeight.w800,
        letterSpacing: -0.6,
      ),
      titleLarge: TextStyle(
        color: EtColors.ink,
        fontWeight: FontWeight.w800,
        letterSpacing: -0.4,
      ),
      titleMedium: TextStyle(
        color: EtColors.ink,
        fontWeight: FontWeight.w700,
        letterSpacing: -0.2,
      ),
      bodyMedium: TextStyle(color: EtColors.ink, height: 1.45),
      bodySmall: TextStyle(color: EtColors.muted, height: 1.4),
    ),
    appBarTheme: const AppBarTheme(
      backgroundColor: Colors.transparent,
      foregroundColor: EtColors.ink,
      elevation: 0,
      scrolledUnderElevation: 0,
      centerTitle: false,
    ),
    cardTheme: CardThemeData(
      color: EtColors.surface,
      elevation: 0,
      margin: EdgeInsets.zero,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(18),
        side: const BorderSide(color: EtColors.border),
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: EtColors.teal,
        foregroundColor: Colors.white,
        disabledBackgroundColor: const Color(0xFFDCE9E6),
        disabledForegroundColor: EtColors.muted,
        elevation: 0,
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 15),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
        textStyle: const TextStyle(
          fontSize: 15,
          fontWeight: FontWeight.w700,
          letterSpacing: -0.1,
        ),
      ),
    ),
    navigationBarTheme: NavigationBarThemeData(
      backgroundColor: EtColors.surface,
      elevation: 0,
      height: 68,
      indicatorColor: EtColors.tealSoft,
      indicatorShape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
      ),
      labelTextStyle: WidgetStateProperty.resolveWith((states) {
        final selected = states.contains(WidgetState.selected);
        return TextStyle(
          fontSize: 12,
          fontWeight: selected ? FontWeight.w700 : FontWeight.w600,
          color: selected ? EtColors.tealDeep : EtColors.muted,
        );
      }),
      iconTheme: WidgetStateProperty.resolveWith((states) {
        final selected = states.contains(WidgetState.selected);
        return IconThemeData(
          size: 22,
          color: selected ? EtColors.teal : EtColors.muted,
        );
      }),
    ),
  );
}

/// Custom vector mark reproducing the EnergyTwin Smart infinity-wave emblem from `frontend/`.
class EnergyTwinLogo extends StatelessWidget {
  final double size;
  const EnergyTwinLogo({super.key, this.size = 38});

  @override
  Widget build(BuildContext context) => Container(
    width: size,
    height: size,
    decoration: BoxDecoration(
      color: const Color(0xFFF0FAF9),
      borderRadius: BorderRadius.circular(size * 0.31),
      border: Border.all(color: const Color(0xFFDCEEEB)),
    ),
    padding: EdgeInsets.all(size * 0.12),
    child: CustomPaint(painter: _LogoWavePainter()),
  );
}

class _LogoWavePainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final sx = size.width / 52.0;
    final sy = size.height / 52.0;
    final path = Path()
      ..moveTo(7 * sx, 27 * sy)
      ..cubicTo(15 * sx, 8 * sy, 25 * sx, 8 * sy, 33 * sx, 27 * sy)
      ..cubicTo(41 * sx, 46 * sy, 45 * sx, 41 * sy, 45 * sx, 26 * sy)
      ..cubicTo(44 * sx, 9 * sy, 30 * sx, 9 * sy, 22 * sx, 27 * sy)
      ..cubicTo(14 * sx, 45 * sy, 7 * sx, 44 * sy, 7 * sx, 27 * sy);

    final paint = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 4.8 * sx
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round
      ..shader = const LinearGradient(
        colors: [Color(0xFF00AEA8), Color(0xFF55C7B0), Color(0xFFF68A4E)],
        stops: [0.0, 0.53, 1.0],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ).createShader(Offset.zero & size);

    canvas.drawPath(path, paint);
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

class EtPanel extends StatelessWidget {
  final Widget child;
  final EdgeInsetsGeometry padding;
  final Gradient? gradient;
  final Color? borderColor;

  const EtPanel({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.all(18),
    this.gradient,
    this.borderColor,
  });

  @override
  Widget build(BuildContext context) => Container(
    decoration: BoxDecoration(
      color: gradient == null ? EtColors.surface : null,
      gradient: gradient,
      borderRadius: BorderRadius.circular(19),
      border: Border.all(color: borderColor ?? EtColors.border),
      boxShadow: const [
        BoxShadow(
          color: EtColors.shadow,
          blurRadius: 24,
          offset: Offset(0, 8),
        ),
      ],
    ),
    padding: padding,
    child: child,
  );
}

class EtEyebrow extends StatelessWidget {
  final String text;
  final Color color;
  final bool dot;

  const EtEyebrow(
    this.text, {
    super.key,
    this.color = EtColors.teal,
    this.dot = false,
  });

  @override
  Widget build(BuildContext context) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      if (dot) ...[
        Container(
          width: 7,
          height: 7,
          decoration: BoxDecoration(
            color: EtColors.liveDot,
            shape: BoxShape.circle,
            boxShadow: const [
              BoxShadow(color: Color(0xFFDCF8F2), spreadRadius: 3.5),
            ],
          ),
        ),
        const SizedBox(width: 9),
      ],
      Flexible(
        child: Text(
          text.toUpperCase(),
          style: TextStyle(
            fontSize: 10.5,
            fontWeight: FontWeight.w800,
            letterSpacing: 1.3,
            color: color,
          ),
          overflow: TextOverflow.ellipsis,
        ),
      ),
    ],
  );
}

class EtStatusPill extends StatelessWidget {
  final String label;
  final Color background;
  final Color foreground;
  final Color? borderColor;
  final IconData? icon;

  const EtStatusPill({
    super.key,
    required this.label,
    required this.background,
    required this.foreground,
    this.borderColor,
    this.icon,
  });

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
    decoration: BoxDecoration(
      color: background,
      borderRadius: BorderRadius.circular(999),
      border: borderColor == null ? null : Border.all(color: borderColor!),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (icon != null) ...[
          Icon(icon, size: 13, color: foreground),
          const SizedBox(width: 5),
        ],
        Text(
          label,
          style: TextStyle(
            fontSize: 11,
            fontWeight: FontWeight.w700,
            color: foreground,
          ),
        ),
      ],
    ),
  );
}

class EtMetricTile extends StatelessWidget {
  final String label;
  final String value;
  final String subtitle;
  final IconData icon;
  final Color iconColor;
  final Color iconBg;
  final Color glowColor;
  final Widget? trailing;

  const EtMetricTile({
    super.key,
    required this.label,
    required this.value,
    required this.subtitle,
    required this.icon,
    required this.iconColor,
    required this.iconBg,
    required this.glowColor,
    this.trailing,
  });

  @override
  Widget build(BuildContext context) => Container(
    clipBehavior: Clip.antiAlias,
    decoration: BoxDecoration(
      color: EtColors.surface,
      borderRadius: BorderRadius.circular(19),
      border: Border.all(color: EtColors.border),
      boxShadow: const [
        BoxShadow(
          color: EtColors.shadow,
          blurRadius: 22,
          offset: Offset(0, 8),
        ),
      ],
    ),
    child: Stack(
      children: [
        Positioned(
          right: -36,
          bottom: -48,
          child: IgnorePointer(
            child: Container(
              width: 136,
              height: 110,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                gradient: RadialGradient(
                  colors: [
                    glowColor.withValues(alpha: 0.58),
                    glowColor.withValues(alpha: 0.0),
                  ],
                ),
              ),
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Container(
                    width: 30,
                    height: 30,
                    decoration: BoxDecoration(
                      color: iconBg,
                      borderRadius: BorderRadius.circular(9),
                    ),
                    child: Icon(icon, size: 17, color: iconColor),
                  ),
                  const SizedBox(width: 9),
                  Expanded(
                    child: Text(
                      label,
                      style: const TextStyle(
                        fontSize: 12,
                        fontWeight: FontWeight.w700,
                        color: EtColors.muted,
                      ),
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                  ?trailing,
                ],
              ),
              const SizedBox(height: 10),
              FittedBox(
                fit: BoxFit.scaleDown,
                alignment: Alignment.centerLeft,
                child: Text(
                  value,
                  style: const TextStyle(
                    fontSize: 22,
                    fontWeight: FontWeight.w800,
                    letterSpacing: -0.6,
                    color: EtColors.ink,
                    fontFeatures: [FontFeature.tabularFigures()],
                  ),
                  maxLines: 1,
                ),
              ),
              const SizedBox(height: 4),
              Text(
                subtitle,
                style: const TextStyle(fontSize: 11.5, color: EtColors.muted),
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
              ),
            ],
          ),
        ),
      ],
    ),
  );
}

class EtEmptyBox extends StatelessWidget {
  final IconData icon;
  final String message;
  final String? hint;
  final VoidCallback? onRefresh;

  const EtEmptyBox({
    super.key,
    required this.icon,
    required this.message,
    this.hint,
    this.onRefresh,
  });

  @override
  Widget build(BuildContext context) => Container(
    width: double.infinity,
    padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 30),
    decoration: BoxDecoration(
      gradient: const LinearGradient(
        colors: [Color(0xFFF8FCFC), Color(0xFFFFF9F5)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderRadius: BorderRadius.circular(16),
      border: Border.all(color: const Color(0xFFD6E9E6)),
    ),
    child: Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Container(
          width: 48,
          height: 48,
          decoration: BoxDecoration(
            color: EtColors.tealSoft,
            borderRadius: BorderRadius.circular(14),
          ),
          child: Icon(icon, size: 24, color: EtColors.teal),
        ),
        const SizedBox(height: 12),
        Text(
          message,
          textAlign: TextAlign.center,
          style: const TextStyle(
            fontSize: 15,
            fontWeight: FontWeight.w700,
            color: EtColors.ink,
          ),
        ),
        if (hint != null) ...[
          const SizedBox(height: 5),
          Text(
            hint!,
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 12.5, color: EtColors.muted),
          ),
        ],
        if (onRefresh != null) ...[
          const SizedBox(height: 12),
          TextButton.icon(
            onPressed: onRefresh,
            icon: const Icon(Icons.refresh, size: 18),
            label: const Text('Actualiser'),
          ),
        ],
      ],
    ),
  );
}
