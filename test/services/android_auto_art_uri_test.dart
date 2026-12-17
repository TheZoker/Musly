import 'package:flutter_test/flutter_test.dart';
import 'package:musly/services/android_auto_service.dart';

void main() {
  group('Android Auto artwork URIs', () {
    const authority = AndroidAutoService.artProviderAuthority;

    test('wraps http(s) cover URLs as content:// URIs', () {
      final original = Uri.parse(
          'https://music.example.com/rest/getCoverArt?id=al-1&size=600&u=me&t=abc&s=xyz');
      final wrapped = AndroidAutoService.wrapArtUri(original);

      expect(wrapped.scheme, 'content');
      expect(wrapped.host, authority);
      expect(wrapped.pathSegments, hasLength(1));
      expect(wrapped.toString(), isNot(contains('=')));
      expect(AndroidAutoService.unwrapArtUri(wrapped), original);
    });

    test('wraps file:// covers', () {
      final original = Uri.file('/data/user/0/com.devid.musly/files/covers/a b.jpg');
      final wrapped = AndroidAutoService.wrapArtUri(original);

      expect(wrapped.scheme, 'content');
      expect(AndroidAutoService.unwrapArtUri(wrapped), original);
    });

    test('leaves android.resource and other URIs unchanged', () {
      final res = Uri.parse('android.resource://com.devid.musly/drawable/ic_auto_recent');
      expect(AndroidAutoService.wrapArtUri(res), res);
      expect(AndroidAutoService.unwrapArtUri(res), res);
      expect(AndroidAutoService.unwrapArtUri(null), isNull);
    });
  });
}
