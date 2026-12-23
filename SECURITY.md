# Security

Found a way to make Flowrivo do something its owner didn't ask for? Please report it privately with [Report a vulnerability](https://github.com/riyadmondol2006/Flowrivo/security/advisories/new), not as a public issue. Say which version and Android you use, and the steps to see it happen.

Only the [latest release](https://github.com/riyadmondol2006/Flowrivo/releases/latest) gets fixes.

What Flowrivo guards, and how:

- Other apps can only run tasks after you switch on **Allow other apps**.
- Websites shown on a screen can't run anything. A page you chose may send commands, and only after you allow that address.
- Browser access needs a long address that is made on the phone, and is off at first.
- Passwords and keys are encrypted with a key that never leaves the phone.
- Updates come from this repository only, and Android checks that they're signed with the same key.
