"""The signing key: saved with a password, replaced by another one, and opened again from the saved copy. Each time an app is made and its signer compared. Usage as the others. Needs openssl and the Android build tools here."""
from lib import *
T=os.path.expanduser('~/Android/Sdk/build-tools/37.0.0'); D='/sdcard/Download'; W='secret12'
def cmd(*c): r=subprocess.run(c,capture_output=True,text=True); return r.stdout+r.stderr
def make():
    sh(f'am force-stop {P}; run-as {P} sh -c "rm -f files/exports/*.apk"'); sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/home'); time.sleep(4)
    if not tap('Make the app',12) and not tap('Make version',2,False): print('     page:',texts()[:40])
    f=made(f'{TMP}/key.apk'); m=re.search(r'SHA-256 digest: (\w+)',cmd(T+'/apksigner','verify','--print-certs','--min-sdk-version','27',f)); os.remove(f); return m and m.group(1)
def signer(p12): return cmd('sh','-c',f"openssl pkcs12 -legacy -in {p12} -passin pass:{W} -nokeys | openssl x509 -outform der | sha256sum").split()[0]
def window():
    """Android's file window. On a phone that has just started it takes its time."""
    for _ in range(15):
        if 'Show roots' in texts(): return
        time.sleep(1)
def choose(name):
    tap('Use another key',12); window()
    if not tap(name,2): tap('Show roots',1); tap('Downloads',1); tap(name,5)
    time.sleep(1.5); return typein(W) and tap('Open',1)
sh('logcat -b crash -c'); sh(f'rm -f {D}/flowrivo-signing-key*.p12 {D}/check-other.p12'); task('kmini',[('alert.flash',{'text':'Hi'})])
first=make(); ok('an app gets a signer',first); sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/home'); time.sleep(3)
ok('asks for a password',tap('Save a copy',12) and typein(W)); tap('Save',1); window()
if 'Files in Downloads' not in texts(): tap('Show roots',1); tap('Downloads',1) # Android opens the folder that was used last.
tap('SAVE',1) or tap('Save',1); time.sleep(2)
mine=f'{TMP}/mine.p12'; other=f'{TMP}/other.p12'; cmd(*A,'pull',f'{D}/flowrivo-signing-key.p12',mine); ok('the saved copy holds the same key and opens elsewhere',os.path.exists(mine) and signer(mine)==first,('copies:',sh("find /sdcard/ -name 'flowrivo-signing-key*'"),texts()[-12:]))
cmd('openssl','req','-x509','-newkey','rsa:2048','-nodes','-keyout',f'{TMP}/o.key','-out',f'{TMP}/o.crt','-days','9000','-subj','/CN=Check'); cmd('openssl','pkcs12','-export','-legacy','-inkey',f'{TMP}/o.key','-in',f'{TMP}/o.crt','-name','k','-out',other,'-passout',f'pass:{W}')
cmd(*A,'push',other,f'{D}/check-other.p12'); sh(f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{D}/check-other.p12')
ok('opens a key made elsewhere',choose('check-other.p12'),texts()[:20]); ok('warns before replacing',tap('Replace',2),texts()[:20]); second=make(); ok('apps are signed with it',second and second==signer(other) and second!=first,(first,second))
sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/home'); time.sleep(3); ok('opens the saved copy',choose('flowrivo-signing-key.p12') and tap('Replace',2),texts()[:20]); ok('and the first key is back',make()==first)
c=sh('logcat -d -b crash'); ok('no crashes',P not in c,c[-500:]); sh(f'rm -f {D}/flowrivo-signing-key*.p12 {D}/check-other.p12')
for f in (mine,other,f'{TMP}/o.key',f'{TMP}/o.crt'):
    if os.path.exists(f): os.remove(f)
