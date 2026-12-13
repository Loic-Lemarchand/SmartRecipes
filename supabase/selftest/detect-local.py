# Banc « IA locale » (2026-12-13) : détecteurs d'objets à vocabulaire ouvert sur les photos du frigo
# (images/proprio). Écrit un rapport au format de banc-local.js, à noter avec :
#   node banc-local.js note images/proprio/resultats/<rapport>.json
#
#   uv run --with ultralytics --with transformers --with pillow detect-local.py yoloe|owlv2 [seuil]
#
# Licences (relevées le 2026-12-13) : YOLOE / YOLO26 d'Ultralytics = AGPL-3.0 (appli commerciale fermée :
# licence entreprise payante) ; OWLv2 (Google) = Apache 2.0. Ce script ne sert qu'à mesurer la qualité.
import json
import pathlib
import sys
import time

ROOT = pathlib.Path(__file__).parent / "images" / "proprio"
ATTENDU = json.loads((ROOT / "attendu.json").read_text(encoding="utf-8"))

# Vocabulaire générique d'une cuisine (anglais pour le modèle → nom français de recette). Volontairement
# large et non calqué sur les photos de test.
VOCAB = {
    "egg": "œufs", "egg carton": "œufs", "milk": "lait", "milk carton": "lait", "butter": "beurre",
    "cheese": "fromage", "yogurt": "yaourt", "cream": "crème fraîche", "chicken": "poulet", "raw meat": "viande",
    "ham": "jambon", "sausage": "saucisses", "bacon": "lardons", "fish": "poisson", "salmon": "saumon",
    "shrimp": "crevettes", "tofu": "tofu", "cucumber": "concombre", "tomato": "tomates", "carrot": "carottes",
    "onion": "oignons", "garlic": "ail", "ginger": "gingembre", "lemon": "citron", "lime": "citron vert",
    "apple": "pommes", "banana": "bananes", "orange": "oranges", "lettuce": "salade", "cabbage": "chou",
    "potato": "pommes de terre", "bell pepper": "poivron", "zucchini": "courgette", "mushroom": "champignons",
    "broccoli": "brocoli", "avocado": "avocat", "strawberry": "fraises", "grapes": "raisin", "herbs": "herbes",
    "parsley": "persil", "basil": "basilic", "pasta": "pâtes", "rice": "riz", "noodles": "nouilles",
    "flour": "farine", "sugar": "sucre", "salt": "sel", "black pepper": "poivre", "pepper grinder": "poivre",
    "cooking oil": "huile", "olive oil": "huile d'olive", "vinegar": "vinaigre", "soy sauce": "sauce soja",
    "ketchup": "ketchup", "mustard": "moutarde", "mayonnaise": "mayonnaise", "jam": "confiture", "honey": "miel",
    "peanut butter": "beurre de cacahuète", "chocolate": "chocolat", "cocoa": "cacao", "coffee": "café",
    "tea": "thé", "bread": "pain", "tortilla": "tortillas", "cereal": "céréales", "canned tuna": "thon",
    "canned food": "conserve", "tomato sauce": "sauce tomate", "pesto": "pesto", "wine": "vin", "beer": "bière",
    "juice": "jus de fruits", "soda": "soda", "energy drink": "boisson énergisante", "spices": "épices",
    "vanilla": "vanille", "raisins": "raisins secs", "nuts": "noix", "almonds": "amandes", "chili": "piment",
    "seaweed": "algues", "breadcrumbs": "chapelure", "couscous": "semoule", "lentils": "lentilles",
    "beans": "haricots", "chickpeas": "pois chiches", "corn": "maïs", "peas": "petits pois", "olives": "olives",
    "pickles": "cornichons", "cream cheese": "fromage frais", "ice cream": "glace", "curry sauce": "sauce curry",
    "sauce bottle": "sauce", "fish sauce": "nuoc mam", "lemon juice": "jus de citron",
}


def report(name, rows, seconds):
    out = ROOT / "resultats" / f"{name}-{int(time.time() * 1000)}.json"
    out.parent.mkdir(exist_ok=True)
    out.write_text(json.dumps({"candidat": name, "frigo": rows, "secondes": seconds}, ensure_ascii=False), encoding="utf-8")
    print(f"-> {out}")


def items(found, sure_at):
    """found : {nom anglais: meilleure confiance} → aliments français, sans doublon."""
    best = {}
    for en, score in found.items():
        fr = VOCAB[en]
        best[fr] = max(best.get(fr, 0), score)
    return [{"name": fr, "sure": s >= sure_at, "score": round(s, 3)} for fr, s in sorted(best.items(), key=lambda x: -x[1])]


def run_yoloe(threshold):
    from ultralytics import YOLOE
    names = list(VOCAB)
    rows = []
    for weights in ("yoloe-26s-seg.pt", "yoloe-11l-seg.pt"):
        try:
            model = YOLOE(weights)
            break
        except Exception as e:  # noqa: BLE001 - poids absents : modèle suivant
            print(f"{weights} indisponible : {e}")
    model.set_classes(names, model.get_text_pe(names))
    for photo in ATTENDU["garde_manger"]:
        t = time.time()
        res = model.predict(str(ROOT / photo["image"]), conf=threshold, verbose=False)[0]
        found = {}
        for cls, conf in zip(res.boxes.cls.tolist(), res.boxes.conf.tolist()):
            en = names[int(cls)]
            found[en] = max(found.get(en, 0), conf)
        rows.append({"image": photo["image"], "items": items(found, threshold * 2), "ms": int((time.time() - t) * 1000)})
        print(photo["image"], [i["name"] for i in rows[-1]["items"]])
    return rows


def run_owlv2(threshold):
    import torch
    from PIL import Image
    from transformers import Owlv2ForObjectDetection, Owlv2Processor
    proc = Owlv2Processor.from_pretrained("google/owlv2-base-patch16-ensemble")
    model = Owlv2ForObjectDetection.from_pretrained("google/owlv2-base-patch16-ensemble")
    names = list(VOCAB)
    queries = [[f"a photo of {n}" for n in names]]
    rows = []
    for photo in ATTENDU["garde_manger"]:
        t = time.time()
        image = Image.open(ROOT / photo["image"]).convert("RGB")
        inputs = proc(text=queries, images=image, return_tensors="pt")
        with torch.no_grad():
            outputs = model(**inputs)
        size = max(image.size)
        result = proc.post_process_grounded_object_detection(outputs, threshold=threshold, target_sizes=torch.tensor([[size, size]]))[0]
        found = {}
        for label, score in zip(result["labels"].tolist(), result["scores"].tolist()):
            en = names[int(label)]
            found[en] = max(found.get(en, 0), score)
        rows.append({"image": photo["image"], "items": items(found, threshold * 2), "ms": int((time.time() - t) * 1000)})
        print(photo["image"], [i["name"] for i in rows[-1]["items"]])
    return rows


if __name__ == "__main__":
    which = sys.argv[1]
    threshold = float(sys.argv[2]) if len(sys.argv) > 2 else (0.15 if which == "yoloe" else 0.2)
    start = time.time()
    rows = run_yoloe(threshold) if which == "yoloe" else run_owlv2(threshold)
    report(f"{which}-{threshold}", rows, round(time.time() - start, 1))
