"""Run the actual Java transport against disposable TLS and an HTTP test double."""
import datetime,os,subprocess,socket,secrets,base64,threading,unittest,ssl
from cryptography.hazmat.primitives.serialization import pkcs12,BestAvailableEncryption
from bridge import serve
from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from test_provider import endpoint,MODEL,NAME,frame
from provider import Ollama

def client_identity():
    key=ec.generate_private_key(ec.SECP256R1())
    name=x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME,'Disposable')])
    now=datetime.datetime.now(datetime.timezone.utc)
    cert=(x509.CertificateBuilder().subject_name(name).issuer_name(name)
          .public_key(key.public_key()).serial_number(x509.random_serial_number())
          .not_valid_before(now-datetime.timedelta(minutes=1))
          .not_valid_after(now+datetime.timedelta(minutes=2)).sign(key,hashes.SHA256()))
    pw=secrets.token_hex(16)
    return [pw,base64.b64encode(pkcs12.serialize_key_and_certificates(
        b'test',key,cert,None,BestAvailableEncryption(pw.encode()))).decode()]

class Wire(unittest.TestCase):
    def run_peer(self,change=None,abort=False,check_only=False):
        s=endpoint()
        self.addCleanup(s.server_close)
        self.addCleanup(s.shutdown)
        orig=s.RequestHandlerClass.do_POST
        class Load(s.RequestHandlerClass):
            def do_POST(self):
                if self.path=='/api/chat' and not any(p=='/api/chat' for p,b in s.calls):
                    if abort:
                        self.connection.settimeout(4)
                        self.rfile.read(int(self.headers.get('Content-Length',0)))
                        s.calls.append((self.path,{'messages':[]}))
                        client.terminate()
                        s.disconnected=self.connection.recv(1)==b''
                        return
                    prev=s.responses[self.path]
                    s.responses[self.path]=dict(model=NAME,done=True,done_reason='load')
                    orig(self)
                    s.responses[self.path]=prev
                else:orig(self)
        s.RequestHandlerClass=Load
        provider=Ollama(s.server_port,[MODEL])
        images=[frame(c) for c in ('red','green','blue')]
        with socket.socket() as listener:
            listener.bind(('127.0.0.1',0));listener.listen(2)
            client=subprocess.Popen(['java','-cp',os.environ['VISION_CP'],'de.eaglemobile.viewer.WireTest']+(['check'] if check_only else []),
                stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
            def display(code):
                client.stdin.write('\n'.join([str(listener.getsockname()[1]),change(code) if change else code,*client_identity(),*images])+'\n')
                client.stdin.flush()
            try:
                serve(listener,provider,display)
            except (EOFError,ValueError,OSError,ConnectionError) as err:
                if not change and not abort:raise
            finally:
                output,err=client.communicate(timeout=8)
        if abort:
            s.shutdown()
            self.assertTrue(provider.stop.is_set())
            self.assertTrue(s.disconnected)
        self.assertNotIn('PRIVATE KEY',err)
        return client.returncode,[b['messages'] for path,b in s.calls if path=='/api/chat'],images

    def test_real_tls(self):
        status,calls,images=self.run_peer()
        self.assertEqual(status,0)
        self.assertEqual(len(calls),3)
        self.assertEqual(calls[0],[])
        self.assertEqual(calls[1][0]['images'],images[:1])
        self.assertEqual(calls[2][0]['images'],images)
        self.assertEqual(set(calls[2][0]),{'role','images','content'})
    def test_disconnect_while_loading(self):
        status,calls,_=self.run_peer(abort=True)
        self.assertNotEqual(status,0)
        self.assertEqual(calls,[[]])

    def test_check_only_rejects_images_after_loading(self):
        status,calls,_=self.run_peer(check_only=True)
        self.assertEqual(status,0)
        self.assertEqual(calls,[[]])

    def test_wrong_pin(self):
        status,calls,_=self.run_peer(lambda c:('A' if c[0]!='A' else 'B')+c[1:])
        self.assertNotEqual(status,0)
        self.assertFalse(calls)
    def test_wrong_token(self):
        status,calls,_=self.run_peer(lambda c:c[:-1]+('A' if c[-1]!='A' else 'B'))
        self.assertNotEqual(status,0)
        self.assertFalse(calls)

if __name__=='__main__':unittest.main()
