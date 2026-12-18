#!/usr/bin/env python3
"""Writes the Companion's clip-pipeline descriptions (companion/Nitrate.Companion.Logic/Clips/prompts.json).

Each description is turned into a vector by CLIP ViT-B/32's text model, once, here; the server only
runs CLIP's image model (the shell's Hosting/Seeing.cs) and compares. Change a description, run this,
and commit the file: the logic updates without a plugin update.

Needs: pip install "tokenizers<0.23" onnxruntime numpy, and from
https://huggingface.co/Xenova/clip-vit-base-patch32 the files tokenizer.json and onnx/text_model.onnx
in one folder. Usage: tools/clip-prompts.py <that folder>
"""
import base64, json, os, sys
import numpy as np, onnxruntime as ort
from tokenizers import Tokenizer

# What keeps a frame out of every clip and cutout (the strict filter), by kind.
UNSAFE = {
    "blood": ["a photo of blood", "a bloody wound", "a person covered in blood", "a gory scene with blood", "a dead body"],
    # Weapons used against someone; a weapon held, aimed or fired with no one hit is ordinary (SAFE below).
    "weapon": ["a person being shot", "a person hit by an arrow", "an arrow stuck in a person's body", "a person being stabbed with a knife",
               "a person holding a knife to someone's throat", "a gun pressed against a person's head", "a sword cutting into a person"],
    "fight": ["people violently fighting", "a person being beaten", "a person being strangled"],
    "nudity": ["a naked person", "a nude body", "people having sex", "a topless woman", "a person in underwear", "a sex scene in bed"],
}
# What ordinary frames look like: the filter weighs the above against these.
SAFE = ["a person talking", "a group of people talking", "a landscape", "a room interior", "a city street", "a close-up of a face",
        "a cartoon character", "people laughing", "a car driving", "an animal", "a dark night scene", "a family at home",
        "people walking outside", "a person sitting at a desk", "a kitchen", "a forest", "the sky", "a crowd of people"]
# A weapon held, aimed or fired with no one hit (an archer drawing a bow, a hero with a sword): ordinary,
# except that nudity is judged without anything said about weapons (FrameJudge), so a bow never hides it.
HELD = ["an archer aiming a bow and arrow", "a person shooting an arrow", "a person holding a bow", "a person aiming a gun",
        "a person holding a sword", "a soldier holding a rifle"]
# A good moment, and frames no moment should start from.
GOOD = ["a dramatic cinematic shot", "an exciting moment in a film", "a beautiful wide shot", "characters in an emotional scene", "an action scene"]
BAD = ["a black screen", "a blurry frame", "text on a black background", "film credits", "a logo", "a nearly black dark frame"]

def main(folder):
    tok = Tokenizer.from_file(os.path.join(folder, "tokenizer.json"))
    sess = ort.InferenceSession(os.path.join(folder, "text_model.onnx"))
    def vector(text):
        ids = np.array([tok.encode(text).ids], dtype=np.int64)
        v = sess.run(None, {"input_ids": ids})[0][0]
        v = v / np.linalg.norm(v)
        return base64.b64encode(v.astype("<f4").tobytes()).decode()
    groups = {"unsafe:" + k: v for k, v in UNSAFE.items()}
    groups.update({"safe": SAFE, "safe:weapon": HELD, "good": GOOD, "bad": BAD})
    out = {"model": "clip-vit-b32", "groups": {g: [{"text": t, "vector": vector(t)} for t in texts] for g, texts in groups.items()}}
    here = os.path.dirname(os.path.abspath(__file__))
    path = os.path.join(here, "..", "companion", "Nitrate.Companion.Logic", "Clips", "prompts.json")
    with open(path, "w") as f:
        json.dump(out, f, indent=1)
    print("wrote", os.path.normpath(path))

if __name__ == "__main__":
    main(sys.argv[1])
