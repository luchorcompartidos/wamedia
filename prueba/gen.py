# TEMPORAL: arma un WhatsApp de mentira (copia .crypt15, archivos y contactos) para probar «Por chat» en un emulador.
import hashlib, os, random, shutil, sqlite3, sys, time, zlib
from Cryptodome.Cipher import AES
from PIL import Image, ImageDraw
from wa_crypt_tools.lib.key.key15 import Key15
from wa_crypt_tools.lib.db.db15 import Database15
from wa_crypt_tools.lib.props import Props
CLAVE='8f1c0a3be5d2479610fe2b7c94d3a85e6b0f17c2d49e3a5870c1b6e2f9a4d013'
OTRA='00'+CLAVE[2:]
W='datos/WhatsApp'; M=W+'/Media'
def ts(d,h=12,m=0,mes=12): return int(time.mktime((2026,mes,d,h,m,0,0,0,-1)))*1000
def foto(ruta,txt,color,lado=900):
    os.makedirs(os.path.dirname(f'{M}/{ruta}'),exist_ok=True)
    im=Image.new('RGB',(lado,lado),color); ImageDraw.Draw(im).text((60,lado//2),txt,fill='white',font_size=80); im.save(f'{M}/{ruta}',quality=92)
def crudo(ruta,n,ini=b''):
    os.makedirs(os.path.dirname(f'{M}/{ruta}'),exist_ok=True); open(f'{M}/{ruta}','wb').write(ini+os.urandom(n))
def esquema(c):
    c.executescript('''
    PRAGMA journal_mode=WAL;
    CREATE TABLE jid(_id INTEGER PRIMARY KEY AUTOINCREMENT, user TEXT NOT NULL, server TEXT NOT NULL, agent INTEGER, device INTEGER, type INTEGER, raw_string TEXT);
    CREATE UNIQUE INDEX jid_raw ON jid(raw_string);
    CREATE TABLE jid_map(lid_row_id INTEGER PRIMARY KEY NOT NULL, jid_row_id INTEGER NOT NULL, sort_id INTEGER);
    CREATE TABLE chat(_id INTEGER PRIMARY KEY AUTOINCREMENT, jid_row_id INTEGER UNIQUE, hidden INTEGER, subject TEXT, created_timestamp INTEGER, archived INTEGER, sort_timestamp INTEGER);
    CREATE TABLE newsletter(chat_row_id INTEGER PRIMARY KEY, name TEXT, name_id INTEGER);
    CREATE TABLE message(_id INTEGER PRIMARY KEY AUTOINCREMENT, chat_row_id INTEGER NOT NULL, from_me INTEGER NOT NULL, key_id TEXT NOT NULL, sender_jid_row_id INTEGER, status INTEGER, timestamp INTEGER, message_type INTEGER, text_data TEXT, sort_id INTEGER NOT NULL DEFAULT 0);
    CREATE TABLE message_media(message_row_id INTEGER PRIMARY KEY, chat_row_id INTEGER, transferred INTEGER, file_path TEXT, file_size INTEGER, media_key BLOB, mime_type TEXT, file_length INTEGER, media_name TEXT, file_hash TEXT);
    CREATE VIRTUAL TABLE message_ftsv2 USING fts4(content, fts_jid, fts_namespace);
    CREATE TRIGGER message_bd AFTER DELETE ON message BEGIN DELETE FROM message_media WHERE message_row_id=old._id; END;
    ''')
class Base:
    def __init__(s,p):
        for x in ('','-wal','-shm'):
            if os.path.exists(p+x): os.remove(p+x)
        s.p=p; s.c=sqlite3.connect(p); esquema(s.c); s.n=0
    def jid(s,u,srv): return s.c.execute('insert into jid(user,server,type,raw_string) values(?,?,?,?)',(u,srv,1 if srv=='g.us' else 0,f'{u}@{srv}')).lastrowid
    def chat(s,j,sub=None): return s.c.execute('insert into chat(jid_row_id,hidden,subject) values(?,0,?)',(j,sub)).lastrowid
    def msj(s,ch,mio,t,ruta=None,txt=None):
        s.n+=1
        m=s.c.execute('insert into message(chat_row_id,from_me,key_id,timestamp,message_type,text_data,sort_id) values(?,?,?,?,?,?,?)',(ch,mio,'K%d'%s.n,t,1 if ruta else 0,txt,s.n)).lastrowid
        if ruta is not None: s.c.execute('insert into message_media(message_row_id,chat_row_id,transferred,file_path,file_size) values(?,?,1,?,0)',(m,ch,ruta))
        return m
    def fin(s): s.c.commit(); s.c.execute('PRAGMA wal_checkpoint(TRUNCATE)'); s.c.close(); return open(s.p,'rb').read()
def cifrar(plano,clave,destino):
    os.makedirs(os.path.dirname(destino),exist_ok=True); k=Key15(key=bytes.fromhex(clave))
    d=Database15(key=k,iv=os.urandom(16)); open(destino,'wb').write(d.encrypt(k,Props(wa_version='2.26.34.7',jid='34'),zlib.compress(plano,6)))
def chica():
    I='WhatsApp Images/'; S=I+'Sent/'
    foto(I+'IMG-20261224-WA0001.jpg','Foto de Juan','#1565C0'); foto(I+'IMG-20261223-WA0004.jpg','Reenviada','#6A1B9A')
    foto(I+'IMG-20261210-WA0002.jpg','Asado 1','#BF360C'); foto(I+'IMG-20261211-WA0003.jpg','Asado 2','#E65100')
    foto(S+'IMG-20261222-WA0005.jpg','Enviada a Lucia','#2E7D32'); foto(I+'Private/IMG-20261220-WA0100.jpg','Cambio de carpeta','#455A64')
    foto(I+'IMG-20261225-WA0200.jpg','Mas nueva que la copia','#AD1457'); foto('.Statuses/abc123.jpg','Un estado','#00838F')
    crudo('WhatsApp Video/VID-20261219-WA0007.mp4',9_000_000); crudo('WhatsApp Voice Notes/202651/PTT-20261221-WA0009.opus',40_000,b'OggS')
    import numpy as np, soundfile as sf
    sf.write('/tmp/v.ogg',0.3*np.sin(np.arange(48000*20)*0.05),48000,format='OGG',subtype='OPUS'); os.replace('/tmp/v.ogg',f'{M}/WhatsApp Voice Notes/202651/PTT-20261221-WA0009.opus')
    os.makedirs(f'{M}/WhatsApp Video/Sent',exist_ok=True); shutil.copy(f'{M}/WhatsApp Video/VID-20261219-WA0007.mp4',f'{M}/WhatsApp Video/Sent/VID-20261220-WA0010.mp4')
    crudo('WhatsApp Documents/Contrato alquiler.pdf',150_000,b'%PDF-1.4\n'); crudo('WhatsApp Documents/Sent/Contrato alquiler.pdf',90_000,b'%PDF-1.4\n')
    for d in ('.Statuses','WhatsApp Voice Notes',S,I+'Private'): open(f'{M}/{d}/.nomedia','w').close()
    b=Base('/tmp/chica.db')
    juan=b.chat(b.jid('5491155551234','s.whatsapp.net')); pn=b.jid('5493515551234','s.whatsapp.net'); lid=b.jid('98765432109876','lid')
    b.c.execute('insert into jid_map values(?,?,1)',(lid,pn)); lucia=b.chat(lid)
    asado=b.chat(b.jid('120363001','g.us'),'Asado del sábado 🔥'); banda=b.chat(b.jid('120363002','g.us'),'Banda: ensayos'); solo=b.chat(b.jid('5492966551234','s.whatsapp.net'))
    est=b.chat(b.jid('status','broadcast')); canal=b.chat(b.jid('120363999','newsletter')); b.c.execute("insert into newsletter values(?,'Noticias de rock',1)",(canal,))
    vacio=b.chat(b.jid('5491100000000','s.whatsapp.net')); lid2=b.jid('11112222333344','lid'); b.c.execute('insert into jid_map values(?,1,2)',(lid2,)); juan2=b.chat(lid2)
    P='Media/'
    b.msj(juan,0,ts(24,18,32),P+I+'IMG-20261224-WA0001.jpg',None); b.msj(juan,0,ts(23,9,5),P+I+'IMG-20261223-WA0004.jpg'); b.msj(asado,1,ts(23,9,7),P+I+'IMG-20261223-WA0004.jpg')
    b.msj(banda,1,ts(23,9,8),P+I+'IMG-20261223-WA0004.jpg'); b.msj(canal,0,ts(2,9,8),P+I+'IMG-20261223-WA0004.jpg')
    b.msj(asado,0,ts(10),P+I+'IMG-20261210-WA0002.jpg'); b.msj(asado,0,ts(11),P+I+'IMG-20261211-WA0003.jpg')
    b.msj(lucia,1,ts(22,20,15),P+S+'IMG-20261222-WA0005.jpg'); b.msj(lucia,0,ts(21,8,1),P+'WhatsApp Voice Notes/202651/PTT-20261221-WA0009.opus')
    b.msj(solo,0,ts(20,8,1),P+I+'IMG-20261220-WA0100.jpg'); b.msj(banda,0,ts(19,23,1),P+'WhatsApp Video/VID-20261219-WA0007.mp4')
    b.msj(juan2,0,ts(18),P+'WhatsApp Documents/Contrato alquiler.pdf'); b.msj(juan,1,ts(17),'/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/Sent/Contrato alquiler.pdf')
    b.msj(asado,1,ts(9),P+'WhatsApp Video/Sent/VID-20261220-WA0010.mp4')
    b.msj(juan,0,ts(5),P+I+'IMG-20261205-WA0050.jpg'); b.msj(vacio,0,ts(5),None,'hola'); b.msj(vacio,0,ts(5),P+I+'IMG-20261205-WA0051.jpg'); b.msj(juan,0,ts(6),'')
    for i in range(500): b.msj(juan,i%2,ts(1),None,'TEXTO-SECRETO-%d'%i)
    b.c.execute("insert into message_ftsv2 values('hola','x','y')")
    return b.fin()
def grande():
    b=Base('/tmp/grande.db'); r=random.Random(5); chats=[b.chat(b.jid('54911%08d'%r.randrange(10**8),'s.whatsapp.net')) for _ in range(400)]+[b.chat(b.jid('1203631%04d'%i,'g.us'),'Grupo %d'%i) for i in range(150)]
    pal=['hola','dale','mañana','jajaja','ensayo','nos vemos','ok','perfecto','sábado','te llamo']
    for i in range(400_000):
        ruta=None
        if i%5==0: ruta='Media/WhatsApp Images/IMG-2026%02d%02d-WA%04d.jpg'%(1+i%12,1+i%28,i//5)
        b.msj(r.choice(chats),r.randrange(2),ts(1+i%25,mes=1+i%12),ruta,' '.join(r.choices(pal,k=12))+' %d'%r.random().__hash__())
    b.msj(chats[0],0,ts(24,18,32),'Media/WhatsApp Images/IMG-20261224-WA0001.jpg')
    return b.fin()
if __name__=='__main__':
    p=chica(); cifrar(p,CLAVE,W+'/Databases/msgstore.db.crypt15'); cifrar(p,OTRA,'datos/otra.crypt15')
    x=open(W+'/Databases/msgstore.db.crypt15','rb').read(); open('datos/rota.crypt15','wb').write(x[:len(x)//2])
    open(W+'/Databases/msgstore-increment-1.db.crypt15','wb').write(b'zip'); os.makedirs('datos/14',exist_ok=True); open('datos/14/msgstore.db.crypt14','wb').write(os.urandom(5000))
    os.replace(W+'/Databases/msgstore.db.crypt15','datos/chica.crypt15')
    B='datos/WhatsApp Business'; os.makedirs(B+'/Media/WhatsApp Business Images',exist_ok=True); Image.new('RGB',(500,500),'#00695C').save(B+'/Media/WhatsApp Business Images/IMG-20261215-WA0001.jpg')
    b=Base('/tmp/neg.db'); b.msj(b.chat(b.jid('5491144443333','s.whatsapp.net')),0,ts(15),'Media/WhatsApp Business Images/IMG-20261215-WA0001.jpg'); cifrar(b.fin(),OTRA,B+'/Databases/msgstore.db.crypt15')
    if len(sys.argv)>1: g=grande(); cifrar(g,CLAVE,'datos/grande.crypt15'); print('grande:',len(g)//2**20,'MB descifrada,',os.path.getsize('datos/grande.crypt15')//2**20,'MB cifrada')
