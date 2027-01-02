"""Small nearest-neighbour motion estimator for the orange marker test only.
Fit from simulated linear and arcing trajectories. No scene files, metadata, or hashes in training.
"""


def trajectory(centres):
    # Translation invariant. The opening poster can be unrelated to the action.
    x0, y0 = centres[1]
    return tuple(v for x, y in centres[2:] for v in (x-x0, y-y0))


def train():
    model = []
    for dx in range(-21, 22, 3):
        for dy in range(-12, 13, 3):
            label = None
            if dx >= 9 and dy >= 3:
                label = "toward lower right"
            if dx <= -9 and dy <= -3:
                label = "toward upper left"
            for arc in (-24, -12, 0, 12, 24):
                points = [(80+i*dx, 51+i*dy+(arc if i in (1,2) else 0)) for i in range(4)]
                model.append((trajectory([(0, 0)] + points), label))
    return tuple(model)


def predict(model, frames):
    if len(frames) != 5:
        return None
    centres = []
    for data in frames:
        if len(data) != 160*112*3:
            return None
        markers = [i//3 for i in range(0, len(data), 3)
                   if data[i] > 220 and 125 < data[i+1] < 205 and data[i+2] < 75]
        n = len(markers)
        if not 110 <= n <= 540:
            return None
        centres.append((sum(p % 160 for p in markers)/n, sum(p // 160 for p in markers)/n))
    sample = trajectory(centres)
    neighbours = sorted(((sum((a-b)**2 for a,b in zip(row,sample)),label)
                         for row,label in model), key=lambda pair: pair[0])[:5]
    if len(neighbours) != 5 or neighbours[-1][0] > 2400:
        return None
    labels = [label for _,label in neighbours]
    return labels[0] if labels.count(labels[0]) >= 4 else None
