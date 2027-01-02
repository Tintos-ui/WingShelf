"""Exercise HTTP, never contact a real daemon."""
import base64, io, json, threading, unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from PIL import Image
import provider as p

def frame(rgb):
    buf=io.BytesIO()
    Image.new("RGB",(72,48),rgb).save(buf,"JPEG")
    return base64.b64encode(buf.getvalue()).decode()

NAME='neutral:v1'
DIGEST='8'*64
MODEL=dict(name=NAME,digest=DIGEST)
class Endpoint(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_GET(self):
        body=json.loads(self.rfile.read(int(self.headers.get('Content-Length',0))) or b'{}')
        self.server.calls.append((self.path,body))
        value=self.server.responses[self.path]
        if self.path=='/api/chat' and self.server.swap:
            self.server.responses['/api/tags']['models'][0]['digest']='9'*64
        data=json.dumps(value).encode()
        self.send_response(200)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(data)))
        self.end_headers()
        self.wfile.write(data)
    do_POST=do_GET

def endpoint():
    s=HTTPServer(('127.0.0.1',0),Endpoint)
    s.calls=[]
    s.swap=False
    s.responses={
      '/api/status':{'cloud':{'disabled':True}},
      '/api/tags':{'models':[dict(MODEL,model=NAME)]},
      '/api/show':{'capabilities':['completion','vision']},
      '/api/chat':dict(model=NAME,done=True,done_reason='stop',message=dict(role='assistant',
              content=json.dumps(dict(title='Fixture',description='Synthetic test.',tags=['test']))))}
    threading.Thread(target=s.serve_forever,daemon=True).start()
    return s

class ProviderTest(unittest.TestCase):
    def setUp(self):
        self.s=endpoint()
        self.addCleanup(self.s.server_close)
        self.addCleanup(self.s.shutdown)
        self.p=p.Ollama(self.s.server_port,[MODEL])
        self.images=[frame(c) for c in ['red','blue','green']]
    def ask(self):
        return self.p.suggest(MODEL,self.images)
    def test_exact_pixels(self):
        self.assertEqual(self.p.list(),[MODEL])
        for n in (1,3):
            self.assertEqual(self.p.suggest(MODEL,self.images[:n])['tags'],['test'])
            wire=[b for path,b in self.s.calls if path=='/api/chat'][-1]
            self.assertEqual(wire['messages'][0]['images'],self.images[:n])
            self.assertEqual(wire['model'],NAME)
            self.assertNotIn('keep_alive',wire)
    def test_refuse_before_chat(self):
        for path,obj in [
            ('/api/status',{'cloud':{'disabled':False}}),('/api/status',{}),
            ('/api/show',{'capabilities':['completion']}),
            ('/api/show',{'capabilities':['vision','completion'],'remote_host':'remote'}),
            ('/api/tags',{'models':[dict(MODEL,remote_model=NAME)]}),
            ('/api/tags',{'models':[dict(MODEL,digest='0'*64)]})]:
            old=self.s.responses[path]
            self.s.responses[path]=obj
            with self.assertRaises(ValueError):self.ask()
            self.s.responses[path]=old
        for frames in ([],['AA=='],self.images*2):
            with self.assertRaises(ValueError):self.p.suggest(MODEL,frames)
        self.assertFalse(any(path=='/api/chat' for path,_ in self.s.calls))
    def test_stale(self):
        self.s.swap=True
        with self.assertRaises(ValueError):self.ask()
    def test_malformed(self):
        for bad in ('{}','{"tags":[],"tags":[],"title":"t","description":""}','{"title":"ok","description":"","tags":[1]}'):
            self.s.responses['/api/chat']['message']['content']=bad
            with self.assertRaises(ValueError):self.ask()
if __name__=='__main__':unittest.main()
