import 'package:flutter_test/flutter_test.dart';
import 'package:smartops_app/src/app.dart';

void main() {
  testWidgets('renders login shell', (tester) async {
    await tester.pumpWidget(const SmartOpsApp());
    await tester.pumpAndSettle();

    expect(find.text('SmartOps Duty Desk'), findsOneWidget);
    expect(find.text('登录进入平台'), findsOneWidget);
  });
}
