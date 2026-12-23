"""Create portable, verified recognition files for direct installs, or Android test fixtures."""
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile, ZIP_DEFLATED, ZIP_STORED
import argparse

def build(output, speech=None, cache=Path.home()/'.gradle/caches/modules-2/files-2.1', abis=None):
    root=Path(__file__).resolve().parents[2]
    output.mkdir(exist_ok=True, parents=True)
    pins=(root/'build-logic/src/main/kotlin/RecognitionBindings.kt').read_text('utf8')
    files=root/'core/files/src'
    pack=(files/'main/kotlin/ru/aktime/core/files/Packs.kt').read_text('utf8')
    voice=(files/'main/kotlin/ru/aktime/core/files/Voice.kt').read_text('utf8')
    sources={}
    for name,group in [('tesseract4android-4.9.0','cz.adaptech.tesseract4android'),
                       ('jni','net.java.dev.jna'), ('vosk-android-0.3.75','com.alphacephei')]:
        src=next((cache/group).rglob(('jna-5.18.1' if name=='jni' else name)+'.aar'))
        if sha256(src.read_bytes()).hexdigest() not in pins: raise ValueError(src)
        sources[name]=src
    if speech and sha256(speech.read_bytes()).hexdigest() not in voice: raise ValueError(speech)
    for abi in abis or ['arm64-v8a','armeabi-v7a','x86','x86_64']:
        for label in ('text','voice'):
            if label=='voice' and not speech: continue
            target=output/f'AKTime-{label}-{abi}.zip'
            with ZipFile(target,'w',ZIP_DEFLATED) as out:
                for name,src in sources.items():
                    if (label=='text') != name.startswith('tesseract'): continue
                    with ZipFile(src) as z:
                        for entry in z.namelist():
                            if entry.startswith('jni/'+abi+'/') and entry.endswith('.so'):
                                out.writestr(Path(entry).name,z.read(entry))
                if label=='text':
                    for lang in ('rus','eng'):
                        src=files/f'androidTest/assets/tessdata/{lang}.traineddata'
                        if sha256(src.read_bytes()).hexdigest() not in pack: raise ValueError(src)
                        out.write(src,src.name)
                else:
                    out.write(speech,'vosk-model-small-ru-0.22.zip',ZIP_STORED)
            print(target.name,target.stat().st_size)
if __name__ == '__main__':
    p=argparse.ArgumentParser()
    p.add_argument('output',type=Path)
    p.add_argument('--speech',type=Path)
    p.add_argument('--abi',action='append',dest='abis')
    build(**vars(p.parse_args()))
