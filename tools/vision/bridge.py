"""Single-use USB tunnel endpoint. Never bind a LAN interface."""
import base64, hashlib, json, os, secrets, select, socket, ssl, struct, tempfile, threading, time
from pathlib import Path
import subprocess
from provider import Ollama, require, decode, approved

def receipt(c):
    return hashlib.sha256(c).digest()

def read(stream):
    header=stream.read(4)
    if not header:raise EOFError()
    require(len(header)==4)
    n=struct.unpack('>I',header)[0]
    require(0<n<=1100000)
    raw=stream.read(n)
    require(len(raw)==n)
    return decode(raw)

def send(sock,obj):
    b=json.dumps(obj,separators=(',',':')).encode()
    sock.sendall(struct.pack('>I',len(b))+b)

def identity():
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version=ssl.TLSVersion.TLSv1_3
    ctx.num_tickets=0
    with tempfile.TemporaryDirectory() as folder:
        key=Path(folder)/'session.key'
        pem=Path(folder)/'session.crt'
        subprocess.run(['openssl','req','-x509','-newkey','ec','-pkeyopt','ec_paramgen_curve:prime256v1',
            '-nodes','-days','1','-subj','/CN=WingShelf Session','-keyout',key,'-out',pem],
            stdin=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True,timeout=8)
        ctx.load_cert_chain(pem,key)
        return ctx,ssl.PEM_cert_to_DER_cert(pem.read_text())

def run_one(tls,provider,call,deadline):
    # Never reuse a connection after cancellation or ambiguous timeout.
    result=[]
    def job():
        try:result.append(call())
        except Exception:result.append(None)
    worker=threading.Thread(target=job,daemon=True)
    worker.start()
    while worker.is_alive():
        if time.monotonic()>=deadline or select.select([tls],[],[],0.15)[0]:
            provider.cancel()
            worker.join(1)
            raise TimeoutError()
    require(result[0] is not None)
    return result[0]

def serve(listener,provider,display):
    require(listener.getsockname()[0]=='127.0.0.1')
    ctx,der=identity()
    secret=secrets.token_bytes(16)
    display(base64.urlsafe_b64encode(receipt(der)+secret).decode())
    listener.settimeout(120)
    with listener.accept()[0] as raw:
        raw.settimeout(10)
        raw.sendall(struct.pack('>H',len(der))+der)
        with ctx.wrap_socket(raw,server_side=True) as registration, registration.makefile('rb') as src:
            data=read(src)
            require(set(data)=={'token','certificate'} and
                    secrets.compare_digest(base64.b64decode(data['token'],validate=True),secret))
            client=base64.b64decode(data['certificate'],validate=True)
            require(0<len(client)<=4096)
            # Trust only this one leaf. Verify possession and pin the identical DER
            # again on the mutually authenticated channel before any request.
            ctx.load_verify_locations(cadata=ssl.DER_cert_to_PEM_cert(client))
            ctx.verify_mode=ssl.CERT_REQUIRED
            send(registration,{'ok':True})
    listener.settimeout(10)
    with listener.accept()[0] as raw:
        raw.settimeout(10)
        with ctx.wrap_socket(raw,server_side=True) as tls, tls.makefile('rb') as stream:
            require(receipt(tls.getpeercert(True))==receipt(client))
            end=time.monotonic()+900
            selected=None
            loaded=False
            for seq in range(1,17):
                remaining=end-time.monotonic()
                require(remaining>0)
                tls.settimeout(min(remaining,240))
                try:msg=read(stream)
                except EOFError:return
                require(msg['seq']==seq and time.monotonic()<end)
                op=msg['op']
                if op=='list' and seq==1 and len(msg)==2:
                    call=provider.list
                    limit=45
                elif op=='load' and seq==2 and len(msg)==3:
                    selected=approved(msg['model'])
                    def warm():
                        provider.load(selected)
                        return True
                    call=warm
                    limit=210
                elif op=='review' and loaded and seq>=3 and msg['model']==selected and len(msg)==4:
                    call=lambda:provider.suggest(selected,msg['images'])
                    limit=155
                else:raise ValueError()
                result=run_one(tls,provider,call,min(end,time.monotonic()+limit))
                loaded=loaded or op=='load'
                send(tls,dict(seq=seq,result=result))

def isolated():
    # Require the dedicated worker and its daemon to share a loopback-only
    # Linux network namespace. The inherited listening socket stays outside.
    import sys
    require(sys.platform=='linux')
    require(socket.if_nameindex() and {n for _,n in socket.if_nameindex()}=={'lo'})
    require(not any(os.getenv(k) for k in ('HTTP_PROXY','HTTPS_PROXY','ALL_PROXY',
                                            'http_proxy','https_proxy','all_proxy')))

def main():
    import sys
    isolated()
    models=decode(Path(sys.argv[1]).read_bytes())
    require(type(models)==list)
    provider=Ollama(11434,models)
    require(provider.list())
    with socket.socket(fileno=0) as listener:
        def display(pin):
            if not sys.stderr.isatty():raise ValueError()
            print('One-use invitation (private, 120 seconds)',pin,file=sys.stderr,flush=True)
        serve(listener,provider,display)

if __name__=='__main__':
    try:main()
    except Exception:raise SystemExit('Connection ended. Check local isolation, installed vision model and pairing.')
