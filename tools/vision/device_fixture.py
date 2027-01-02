"""Disposable Android instrumentation only. Explicit synthetic Ollama HTTP substitute."""
import base64,hashlib,json,os,socket,subprocess,threading
from http.server import BaseHTTPRequestHandler,HTTPServer
from bridge import serve
from provider import Ollama,require

name='synthetic:vision'
model={'name':name,'digest':'8'*64}
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def do_GET(self):
        body=json.loads(self.rfile.read(int(self.headers.get('Content-Length',0))) or b'{}')
        if self.path=='/api/status':out={'cloud':{'disabled':True}}
        elif self.path=='/api/show':out={'capabilities':['vision','completion']}
        elif self.path=='/api/tags':out={'models':[model]}
        elif self.path=='/api/chat':
            require(body['model']==name)
            out=dict(model=name,done=True,done_reason='load')
            if body['messages']==[]:self.server.loads+=1
            if body['messages']:
                msg,=body['messages']
                require(set(msg)=={'role','images','content'})
                hashes=[]
                for data in msg['images']:
                    frame=base64.b64decode(data,validate=True)
                    require(frame.startswith(b'\xff\xd8\xff'))
                    hashes.append(hashlib.sha256(frame).hexdigest())
                self.server.receipts.append(hashes)
                out.update(done_reason='stop',message={'role':'assistant','content':json.dumps(
                    dict(title='Test only',description='Synthetic response',tags=['fixture']))})
        else:raise ValueError()
        data=json.dumps(out).encode()
        self.send_response(200)
        self.send_header('Content-Type','application/json')
        self.send_header('Content-Length',str(len(data)))
        self.end_headers()
        self.wfile.write(data)
    do_POST=do_GET

def main():
    require(os.getenv('GITHUB_ACTIONS')=='true' and os.getenv('RUNNER_ENVIRONMENT')=='github-hosted')
    require(subprocess.check_output(['adb','shell','getprop','ro.kernel.qemu']).strip()==b'1')
    pkg='de.eaglemobile.viewer'
    def display(code):
        subprocess.run(['adb','shell','-T',"run-as "+pkg+" sh -c 'cat > files/usb-temp && mv files/usb-temp files/usb-ready'"],
                       input=code.encode(),timeout=8,check=True)
    with HTTPServer(('127.0.0.1',0),Handler) as server,socket.socket() as sock:
        server.receipts=[]
        server.loads=0
        threading.Thread(target=server.serve_forever,daemon=True).start()
        sock.bind(('127.0.0.1',0));sock.listen(2)
        subprocess.run(['adb','reverse','tcp:49523','tcp:'+str(sock.getsockname()[1])],check=True,timeout=8)
        try:
            serve(sock,Ollama(server.server_port,[model]),display)
            require(not server.receipts and server.loads==1)
            print('Connection check loaded only the selected model. Zero images and zero prompts.')
            serve(sock,Ollama(server.server_port,[model]),display)
            require(server.loads==2)
            expected=json.loads(subprocess.check_output(['adb','exec-out','run-as',pkg,'cat','files/usb-hashes'],timeout=8))
            require(server.receipts==expected and sorted(map(len,expected))==[1,2,3])
            print('Matched all six reviewed JPEGs in order at the HTTP test double. No model inference.')
        finally:
            subprocess.run(['adb','reverse','--remove','tcp:49523'],timeout=8,check=True)

if __name__=='__main__':main()
