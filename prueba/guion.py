# TEMPORAL: maneja la app en el emulador, comprueba lo que se ve y saca capturas.
import os, re, subprocess, sys, time, html
from PIL import Image
sys.path.insert(0, os.path.dirname(__file__))
from gen import CLAVE, OTRA
PK='com.luchor.wamedia'; WA='/sdcard/Android/media/com.whatsapp/WhatsApp'; os.makedirs('capturas',exist_ok=True); mal=[]; n=[0]; log=open('capturas/log.txt','w')
def decir(*a):
    t=' '.join(str(x) for x in a); print(t,flush=True); log.write(t+'\n'); log.flush()
def adb(*a,ent=None): return subprocess.run(['adb',*a],capture_output=True,text=True,errors='replace',input=ent).stdout
def sh(c): return adb('shell',c)
def nodos():
    for _ in range(6):
        sh('uiautomator dump /sdcard/v.xml'); x=sh('cat /sdcard/v.xml'); sh('rm -f /sdcard/v.xml')
        if '<node' in x: break
        time.sleep(1)
    r=[]
    for m in re.finditer(r'<node ([^>]*)',x):
        d=dict(re.findall(r'([\w-]+)="([^"]*)"',m[1])); d['text']=html.unescape(d.get('text','')); d['b']=list(map(int,re.findall(r'-?\d+',d.get('bounds','0 0 0 0')))); r.append(d)
    if any("isn't responding" in d['text'] for d in r):      # cartel del lanzador del emulador, ajeno a la app
        b=[d['b'] for d in r if d['text']=='Close app']
        if b: decir('    (se cierra un cartel del emulador)'); sh(f'input tap {(b[0][0]+b[0][2])//2} {(b[0][1]+b[0][3])//2}'); time.sleep(3); return nodos()
    return r
def textos(): return [d['text'] for d in nodos() if d['text'].strip()]
def esperar(t,seg=30,clase=None):
    f=time.time()+seg
    while time.time()<f:
        for d in nodos():
            if re.search(t,d['text'],re.I) or re.search(t,html.unescape(d.get('content-desc','')),re.I): return d
        time.sleep(.6)
    return None
def tocar(t,seg=20):
    d=esperar(t,seg)
    if not d: mal.append('no está: '+t); decir('MAL  no está «%s». Se ve:'%t, textos()); foto('falta'); return False
    x,y=(d['b'][0]+d['b'][2])//2,(d['b'][1]+d['b'][3])//2; sh(f'input tap {x} {y}'); time.sleep(1); return True
def foto(nom):
    n[0]+=1; f=f'capturas/{n[0]:02d}-{nom}.png'; open(f,'wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
    try: i=Image.open(f).convert('RGB'); i.thumbnail((540,1200)); i.save(f[:-4]+'.jpg',quality=80)
    except Exception as e: decir('sin captura',nom,e)
    os.remove(f)
def teclado():
    if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent KEYCODE_BACK'); time.sleep(1)
def escribir(t):
    d=[x for x in nodos() if 'EditText' in x.get('class','')][0]; sh(f"input tap {d['b'][0]+60} {d['b'][1]+40}"); time.sleep(1)
    sh('input keycombination 113 29'); sh('input keyevent 67'); sh('input text '+t) if t else None; time.sleep(1); teclado()
def ver(nom,ok,extra=''):
    decir(('ok   ' if ok else 'MAL  ')+nom,extra)
    if not ok: mal.append(nom)
def hay(t,seg=15): return esperar(t,seg) is not None
def contacto(nombre,num):
    sh('content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:')
    i=re.findall(r'_id=(\d+)',sh('content query --uri content://com.android.contacts/raw_contacts --projection _id'))[-1]
    sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{i} --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'{nombre}'")
    sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{i} --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:'{num}' --bind data2:i:2")
def copia(f,nombre='msgstore.db.crypt15'): adb('push',f,'/sdcard/t'); sh(f'mv /sdcard/t {WA}/Databases/{nombre}; touch {WA}/Databases/{nombre}')
def abrir(): sh(f'am force-stop {PK}'); sh(f'am start -n {PK}/.MainActivity'); time.sleep(3)

adb('root'); time.sleep(3); adb('wait-for-device'); sh('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put secure show_ime_with_hard_keyboard 1; settings put global hide_error_dialogs 1'); time.sleep(30)
decir('Android',sh('getprop ro.build.version.release').strip(), adb('install','-r','app/build/outputs/apk/release/app-release.apk').strip())
sh(f'appops set {PK} MANAGE_EXTERNAL_STORAGE allow; mkdir -p {WA}'); adb('push','datos/WhatsApp/.',WA); copia('datos/14/msgstore.db.crypt14','msgstore.db.crypt14')
contacto('Juan Pérez','011 15-5555-1234'); contacto('Lucía Gómez','+54 9 351 555-1234')
decir('contactos:',sh('content query --uri content://com.android.contacts/data/phones --projection display_name:data1:data4').strip())
sh('logcat -c')
# 1) sin copia con clave
abrir(); foto('inicio'); tocar('Por chat'); ver('explica cómo activar la copia',hay('Falta activar')); ver('dice qué copia hay',hay('msgstore.db.crypt14')); foto('ayuda')
# 2) aparece la copia con clave
copia('datos/chica.crypt15'); tocar('Ya la activé'); ver('pide la clave',hay('Clave de la copia de WhatsApp')); foto('clave-tapada')
for d in nodos():
    if d['text'].strip(): decir('   ',d['b'],d['text'].replace('\n',' / ')[:110])
def clave(k):
    escribir(k)
clave(CLAVE[:40]); g=esperar('Probar y guardar'); ver('clave corta: botón apagado y cuenta',g and g['enabled']=='false' and hay('40 de 64'))
clave(OTRA); tocar('Probar y guardar'); ver('clave equivocada: avisa',hay('no abre la copia')); foto('clave-mal-tapada')
clave(CLAVE); decir('    control:',[t for t in textos() if 'de 64' in t]); tocar('Probar y guardar')
# 3) permiso de contactos y lista
ver('pide contactos',hay('contacts')); foto('permiso'); tocar('^Allow$'); time.sleep(2); t=textos(); decir('   ',t); foto('lista')
j=' | '.join(t)
for x in ('Juan Pérez','Lucía Gómez','Asado del sábado','Banda: ensayos','Noticias de rock','Estados','Sin chat identificado','2966'): ver('está '+x,x in j)
ver('no aparece un chat sin archivos','0000-0000' not in j and '1100000000' not in j); ver('orden: Juan primero, sin chat último',[i for i in t if 'archivo' in i and '·' in i and 'copia del' not in i][0].startswith('4 archivos') and any('6 chats con archivos' in i for i in t) and 'Sin chat' in [x for x in t if 'archivo' not in x][-1],'')
ver('Juan: 4 archivos (une número y lid)', re.search(r'Juan Pérez \| 4 archivos',j) is not None)
ver('el privado se encuentra por nombre', re.search(r'2966[^|]*\| 1 archivo ',j) is not None)
# 4) buscar
escribir('lucia'); t=textos(); ver('buscar «lucia» sin acento','Lucía Gómez' in t and 'Juan Pérez' not in t); foto('buscar'); escribir('5555'); ver('buscar por número','Juan Pérez' in textos()); escribir('')
# 5) archivos del chat
tocar('Juan Pérez'); time.sleep(2); t=textos(); decir('   ',t); foto('juan'); j=' | '.join(t)
ver('del más nuevo al más viejo', j.find('IMG-20261224')<j.find('IMG-20261223')<j.find('Contrato')); ver('dice los otros chats','También en: Asado del sábado' in j and '1 más' in j); ver('hora del mensaje','24/12/2026 18:32' in j)
def probar_abrir(que,nom):
    sh('logcat -c'); tocar(que); time.sleep(3); l=[x.split('START',1)[1][:230] for x in sh('logcat -d').splitlines() if 'START u0' in x and ('VIEW' in x or 'CHOOSER' in x)]
    decir('    abrir',nom,'->',l[-1:],'| arriba:',re.findall(r'topResumedActivity=.*? (\S+/\S+)',sh('dumpsys activity activities'))[:1]); foto('abrir-'+nom)
    for _ in range(4):
        if hay('Marcar todo',2): break
        sh('input keyevent KEYCODE_BACK'); time.sleep(1)
    return bool(l)
ver('abre una foto',probar_abrir('IMG-20261224','foto')); ver('abre un documento enviado (carpeta oculta)',probar_abrir('88 KB','documento'))
sh('input keyevent KEYCODE_BACK'); time.sleep(1); tocar('Lucía Gómez'); time.sleep(1); foto('lucia'); ver('abre una nota de voz (carpeta oculta)',probar_abrir('PTT-','nota')); ver('abre una foto enviada (carpeta oculta)',probar_abrir('IMG-20261222','enviada'))
u='content://com.luchor.wamedia.archivos/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp%20Voice%20Notes/202651/PTT-20261221-WA0009.opus'
ver('el préstamo de archivos entrega el archivo entero',sh(f'content read --uri "{u}" | wc -c').strip()==sh(f'stat -c %s "{WA}/Media/WhatsApp Voice Notes/202651/PTT-20261221-WA0009.opus"').strip(),sh(f'content read --uri "{u}" | wc -c').strip()+' bytes')
ver('y no presta nada de afuera',sh(f'content read --uri content://com.luchor.wamedia.archivos/data/data/{PK}/shared_prefs/clave_copia.xml 2>/dev/null').strip()=='' and sh(f'content read --uri content://com.luchor.wamedia.archivos/sdcard/../../data/data/{PK}/shared_prefs/clave_copia.xml 2>/dev/null').strip()=='')
# 7) sin pedir la clave de nuevo + «En:» en Más pesados y Repetidos
abrir(); tocar('^Escanear$'); time.sleep(6); tocar('Más pesados'); time.sleep(2); t=textos(); j=' | '.join(t); ver('«En:» en Más pesados','En: ' in j,[x for x in t if 'En: ' in x][:3]); foto('mas-pesados'); sh('input keyevent KEYCODE_BACK'); time.sleep(1); tocar(r'^Repetidos \('); tocar('2 copias'); time.sleep(1); t=textos(); ver('«En:» en Repetidos',any('En: Banda' in x for x in t) and any('En: Asado' in x for x in t)); foto('repetidos')
# 6) mover a Revisar desde el chat, y que desaparezca de los dos chats
abrir(); tocar('Por chat'); tocar('Banda: ensayos'); time.sleep(1); tocar('Marcar todo'); foto('marcados'); tocar('Mover a Revisar'); ver('avisa que está en otros chats',hay('también está.n. en otros chats')); foto('confirmar'); tocar('^MOVER$|^Mover$'); time.sleep(3); t=textos(); ver('el chat vacío se cierra solo','Banda: ensayos' not in t,t[:6]); j=' | '.join(t); ver('y se descuenta en Juan',re.search(r'Juan Pérez \| 3 archivos',j) is not None); foto('despues-de-mover')
# 8) base descifrada borrada, clave no guardada a la vista
r=f'/data/data/{PK}'; ver('no queda la base descifrada',sh(f'ls {r}/cache').find('copia-')<0,sh(f'ls {r}/cache').split()); p=sh(f'cat {r}/shared_prefs/clave_copia.xml'); ver('la clave no está a la vista','"wa"' in p and CLAVE[:12] not in p); ver('no guarda mensajes',sh(f'grep -c TEXTO-SECRETO {r}/databases/* 2>/dev/null').count(':0')>=1 and not re.search(r':[1-9]',sh(f'grep -c TEXTO-SECRETO {r}/databases/*')))
# 9) copia dañada y copia con otra clave
copia('datos/rota.crypt15'); abrir(); tocar('Por chat'); ver('copia dañada: avisa y muestra la anterior',hay('incompleta o dañada') and hay('Juan Pérez')); foto('rota')
copia('datos/otra.crypt15'); tocar('Actualizar'); ver('clave cambiada: ofrece cargar la nueva',hay('Cargar la clave nueva')); tocar('Cargar la clave nueva'); clave(OTRA); tocar('Probar y guardar'); ver('con la nueva anda',hay('Juan Pérez') and not hay('Cargar la clave',2))
# 10) copia grande
if os.path.exists('datos/grande.crypt15'):
    copia('datos/grande.crypt15'); sh('input keyevent KEYCODE_BACK'); abrir(); tocar('Por chat'); hay('Cargar la clave nueva'); tocar('Cargar la clave nueva'); clave(CLAVE); t0=time.time(); tocar('Probar y guardar'); foto('grande-leyendo'); ok=False
    while time.time()-t0<120 and not ok: ok='1 chat con archivos' in ' '.join(textos())
    ver('copia de 400 mil mensajes',ok,f'{time.time()-t0:.0f} s'); decir('   ',re.findall(r'(TOTAL PSS:\s+\d+|Dalvik Heap\s+\d+)',sh(f'dumpsys meminfo {PK}'))); foto('grande')
# 12) WhatsApp Business: otra clave, otra lista
sh('mkdir -p "/sdcard/Android/media/com.whatsapp.w4b/WhatsApp Business"'); adb('push','datos/WhatsApp Business/.','/sdcard/Android/media/com.whatsapp.w4b/WhatsApp Business'); abrir(); tocar('Por chat'); ver('entra en el que ya tiene clave',hay('Buscar contacto'))
tocar('^WhatsApp$'); tocar('^WhatsApp Business$'); ver('Business pide su clave',hay('Clave de la copia de WhatsApp Business')); clave(OTRA); tocar('Probar y guardar'); ver('Business: su lista',hay('4444-3333')); foto('business')
tocar('^WhatsApp Business$'); tocar('^WhatsApp$'); ver('vuelve a WhatsApp sin pedir nada',hay('8360-4450'))
# 11) olvidar
sh('input keyevent KEYCODE_MENU'); time.sleep(1)
if not hay('Olvidar',2): tocar('More options')
tocar('Olvidar la clave'); foto('olvidar'); tocar('^OLVIDAR$|^Olvidar$'); ver('olvida y vuelve a pedir la clave',hay('Clave de la copia de WhatsApp')); ver('se borró todo','"wa"' not in sh(f'cat {r}/shared_prefs/clave_copia.xml'))
c=sh('logcat -d -b crash'); ver('sin cierres inesperados',PK not in c,c[-1500:] if PK in c else '')
decir('RESULTADO:','TODO BIEN' if not mal else f'{len(mal)} MAL: {mal}'); sys.exit(1 if mal else 0)
