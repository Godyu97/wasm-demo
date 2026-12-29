import * as T from "three";
import { Field as F, HEADER, STRIDE, Signal, type RaceView, colors } from "../simulation";
import { Parts, Vec } from "./geometry";
import { Finishes, jacket, motorcycle } from "./motorcycle";
import { FLOW_FLAME_PALETTE, FLOW_TAIL_COLORS } from "./effects";

const black = 0x12121b,
  gray = 0x373741,
  white = 0xece7df,
  silver = 0xa29ca5;
function helmet(color: string, mat: Finishes, high: boolean) {
  const shell = new Parts(),
    base = new Parts();
  const segments = high ? 32 : 14;
  base.rod([0, -0.21, 0.032], [0, -0.058, 0], 0.104, black, 0.118);
  shell.oval([0, 0, 0], [0.191, 0.211, 0.22], color, [0.08, 0, 0], segments);
  shell.oval([0, 0.016, 0.008], [0.112, 0.211, 0.225], black, undefined, segments);
  base.oval([0, -0.07, -0.012], [0.194, 0.126, 0.224], black, undefined, segments);
  shell.oval([0, 0.006, -0.065], [0.2, 0.106, 0.198], 0x191b31, undefined, segments);
  shell.box([0, -0.106, -0.132], [0.316, 0.083, 0.205], color, [0.25, 0, 0], 0.04);
  for (const d of [-1, 1]) {
    shell.oval(
      [d * 0.096, 0.013, 0.009],
      [0.046, 0.19, 0.201],
      white,
      [0, d * 0.038, d * -0.11],
      segments,
    );
    base.box([d * 0.09, 0.038, 0.166], [0.158, 0.032, 0.067], black, [0.35, d * 0.38, d * 0.04], 0.018);
    shell.rod([d * 0.198, -0.013, -0.019], [d * 0.206, -0.013, -0.019], 0.039, silver);
    shell.rod([d * 0.203, -0.013, -0.019], [d * 0.21, -0.013, -0.019], 0.029, black);
    base.rod([d * 0.046, 0.13, 0.166], [d * 0.112, 0.159, 0.084], 0.012, black);
    base.box(
      [d * 0.081, -0.054, 0.196],
      [0.107, 0.028, 0.037],
      color,
      [-0.17, d * 0.27, d * 0.18],
      0.011,
    );
  }
  const group = new T.Group();
  group.add(base.mesh(mat.leather), shell.mesh(mat.paint));
  return group;
}

function accessories(mat: Finishes) {
  const bat = new Parts();
  bat.rod([0, 0, 0], [0, 0.42, 0], 0.022, black, 0.032);
  bat.rod([0, 0.39, 0], [0, 1.05, 0], 0.03, 0xcc9661, 0.067);
  bat.rod([0, 1.04, 0], [0, 1.15, 0], 0.067, 0xeac18e, 0.055);
  const chain = new Parts();
  for (let i = 0; i < 17; i++) {
    const link = new T.TorusGeometry(0.041, 0.012, 5, 8).scale(0.7, 1.42, 1);
    chain.add(link, silver, [0, 0.088 * i, 0], [0, (i % 2) * 1.39, 0]);
  }
  return [chain.mesh(mat.frame), bat.mesh(mat.frame)];
}

function limb(a: Vec, b: Vec, c: Vec, d: number, leg: boolean, color: string, mat: Finishes) {
  const joint = new T.Group(),
    end = new T.Group();
  joint.position.set(...a);
  end.position.set(...b);
  const upper = new Parts(),
    lower = new Parts();
  if (leg) {
    upper.rod([0, 0, 0], b, 0.129, black, 0.11);
    upper.oval([d * 0.048, -0.064, -0.16], [0.104, 0.118, 0.216], black, [0.35, 0, 0]);
    upper.rod([d * 0.118, -0.031, 0.01], [d * 0.195, -0.118, -0.272], 0.049, color, 0.032);
    upper.rod([d * 0.134, -0.078, 0.008], [d * 0.201, -0.15, -0.274], 0.024, white, 0.025);
    upper.oval(b, [0.118, 0.122, 0.119], gray);
    lower.rod([0, 0, 0], c, 0.107, black, 0.075);
    lower.rod([d * 0.05, -0.041, 0.034], [d * 0.045, -0.255, 0.225], 0.083, color, 0.066);
    lower.oval([c[0], c[1] + 0.084, c[2] - 0.05], [0.1, 0.132, 0.096], black, [-0.62, 0, 0]);
    lower.box([c[0], c[1], c[2] - 0.032], [0.172, 0.152, 0.341], black, [0.22, 0, 0], 0.053);
    lower.box([c[0], c[1] - 0.062, c[2] - 0.04], [0.182, 0.048, 0.361], gray, [0.22, 0, 0], 0.022);
    lower.box([c[0], c[1] + 0.021, c[2] + 0.122], [0.139, 0.046, 0.025], white, [0.22, 0, 0], 0.008);
  } else {
    upper.rod([0, 0, 0], b, 0.113, color, 0.087);
    upper.oval([0, 0, 0], [0.137, 0.118, 0.147], color);
    upper.oval([d * 0.031, 0.052, 0.004], [0.121, 0.075, 0.13], black);
    upper.rod([d * 0.029, -0.066, 0.003], [d * 0.16, -0.16, 0.015], 0.072, color, 0.074);
    const scale = (f: number): Vec => [b[0] * f, b[1] * f, b[2] * f];
    upper.rod(scale(0.44), scale(0.59), 0.111, white, 0.106);
    upper.rod(scale(0.63), scale(0.7), 0.105, black, 0.1);
    upper.oval(b, [0.099, 0.1, 0.104], black);
    lower.rod([0, 0, 0], c, 0.094, black, 0.064);
    lower.rod([0, -0.006, -0.052], [d * -0.018, 0.019, -0.234], 0.087, color, 0.073);
    lower.rod([0, 0.034, -0.26], c, 0.084, gray, 0.077);
    lower.oval(c, [0.091, 0.078, 0.108], black);
    lower.box([c[0], c[1] + 0.053, c[2]], [0.141, 0.064, 0.116], color, [0, 0, 0], 0.027);
  }
  joint.add(upper.mesh(mat.leather));
  end.add(lower.mesh(mat.leather));
  joint.add(end);
  return { joint, end };
}

export function racer(
  index: number,
  mat: Finishes,
  paint = colors[index],
  neon = colors[index],
  high = index === 0,
  jacketPaint = paint,
) {
  const bike = motorcycle(index, mat, paint, neon, high);
  const { root, chassis } = bike;
  const body = new T.Group(),
    torso = new T.Group(),
    head = helmet(paint, mat, high);
  const pelvis = new Parts().oval([0, 0.954, 0.249], [0.261, 0.147, 0.238], black);
  pelvis.rod([0, 1.006, 0.224], [0, 1.057, 0.212], 0.226, gray, 0.221);
  body.add(torso, pelvis.mesh(mat.leather));
  chassis.add(body);
  torso.position.set(0, 1.003, 0.205);
  torso.add(jacket(index, mat, jacketPaint, high), head);
  head.position.set(0, 0.729, -0.05);
  type Limb = ReturnType<typeof limb> & { d: number };
  const arms: Limb[] = [],
    legs: Limb[] = [];
  for (const d of [-1, 1]) {
    const arm = limb(
      [d * 0.265, 1.394, -0.088],
      [d * 0.186, -0.265, 0.018],
      [d * -0.045, -0.063, -0.437],
      d,
      false,
      paint,
      mat,
    );
    const leg = limb(
      [d * 0.175, 0.943, 0.235],
      [d * 0.131, -0.219, -0.364],
      [d * 0.022, -0.332, 0.385],
      d,
      true,
      paint,
      mat,
    );
    arms.push({ ...arm, d });
    legs.push({ ...leg, d });
    body.add(arm.joint, leg.joint);
  }
  const gear = accessories(mat);
  body.add(...gear);
  const hand = new T.Vector3();
  const base = HEADER + STRIDE * index;
  let wheelRotation = 0,
    prevSpeed = 0,
    brakeGlow = 0,
    heatGlow = 0,
    heave = 0,
    heaveVel = 0,
    airPeak = 0;
  function update(sim: RaceView, dt: number, time: number, launch = 0, touchdown = 0) {
    const s = sim.now;
    sim.pose(index, root.position, root.quaternion);
    const dist = sim.value(F.Distance, index);
    const offset = sim.value(F.Offset, index);
    const groundY = sim.road.sample(dist, 1);
    const flight = Math.max(0, root.position.y - groundY);
    const bank = sim.road.bank(sim.trackId, dist);
    const groundBlend = 1 - T.MathUtils.smoothstep(flight, 0, 0.9);
    const dxBank = offset * (Math.cos(bank) - 1) * groundBlend;
    const dyBank = offset * Math.sin(bank) * groundBlend;
    root.position.x -= dxBank * sim.road.sample(dist, 4);
    root.position.y += dyBank;
    root.position.z += dxBank * sim.road.sample(dist, 3);

    const lean = sim.value(F.Lean, index),
      side = s[base + F.Side],
      phase = s[base + F.Phase],
      pitch = s[base + F.Pitch],
      events = s[base + F.Events];
    const w = s[base + F.Weapon],
      boost = s[base + F.Crash] ? 0 : s[base + F.Boost],
      speed = s[base + F.Speed],
      stun = s[base + F.Stun];
    const crash = s[base + F.Crash],
      fall = crash > 0 ? 2.25 - crash : 0;
    const dir = s[base + F.HitDirection] || 1;
    const braking = !crash && (pitch < -0.025 || (dt > 0.001 && (prevSpeed - speed) / dt > 11));
    prevSpeed = speed;
    brakeGlow = dt > 0 ? T.MathUtils.damp(brakeGlow, braking ? 1 : 0, braking ? 18 : 10, dt) : braking ? 1 : 0;

    // Spring-damper visual suspension heave: landing compression, boost/shift squat & curb chatter.
    if (flight > 0.08) airPeak = Math.max(airPeak, flight);
    const landed = touchdown > 0 ? touchdown : airPeak > 0.12 && flight < 0.03 ? Math.min(1, Math.sqrt(airPeak)) : 0;
    if (landed > 0) {
      heaveVel -= 0.65 + landed * 1.15;
      airPeak = 0;
    }
    if (events & Signal.Shift) heaveVel -= 0.42;
    const squat = -0.032 * boost - 0.02 * launch;
    if (dt > 0) {
      heaveVel += ((squat - heave) * 140 - heaveVel * 16) * dt;
      heave = T.MathUtils.clamp(heave + heaveVel * dt, -0.14, 0.07);
    } else {
      heave = heaveVel = airPeak = 0;
    }
    const onCurb = flight < 0.05 && Math.abs(offset) > sim.road.width - 1.0 && speed > 10;
    const chatter = onCurb ? Math.sin(time * 78 + index) * 0.015 * Math.min(1, speed / 40) : 0;

    chassis.rotation.z = lean + bank * groundBlend * 0.55 - dir * Math.min(fall * 4, 1.32);
    chassis.position.y = Math.max(0, Math.abs(Math.sin(lean)) * 0.052 + Math.min(0.23, fall) + heave + chatter);
    chassis.rotation.y = fall * 0.74;
    wheelRotation = s[0] === 0 ? 0 : (wheelRotation - (dt * speed) / 0.36) % 6.283185;
    bike.front.rotation.x = bike.back.rotation.x = wheelRotation;
    bike.front.rotation.y = -s[base + F.Steering] * 0.095;
    bike.contact.position.y = Math.min(0, groundY + dyBank - root.position.y);
    bike.contact.rotation.x = -sim.value(F.Pitch, index);
    bike.contact.rotation.z = bank * groundBlend;
    bike.glow.scale.set((boost ? 1.1 : 0.87) + brakeGlow * 0.74, 0.28 + brakeGlow * 0.24, 1);
    if (high) {
      bike.glow.material.color.setRGB(
        1.3 + brakeGlow * 2.7,
        0.33 + brakeGlow * 0.12,
        0.19 - brakeGlow * 0.06,
      );
    }
    bike.flames.visible = boost > 0;
    const flowTier = high ? Math.min(3, Math.max(0, sim.flowTier)) : 0;
    if (high) {
      const pal = FLOW_FLAME_PALETTE[flowTier];
      bike.flameMat.uniforms.uOuter.value.set(pal.outer[0], pal.outer[1], pal.outer[2]);
      bike.flameMat.uniforms.uTip.value.set(pal.tip[0], pal.tip[1], pal.tip[2]);
      bike.flameMat.uniforms.uFlare.value.set(pal.flare[0], pal.flare[1], pal.flare[2]);
    }
    if (boost)
      for (const jet of bike.flames.children) {
        jet.scale.z =
          (high ? 1.72 : 1.24) + launch * 0.86 + 0.12 * Math.sin(time * 48 + jet.position.x);
      }
    if (bike.heat) {
      const targetHeat = crash ? 0 : Math.min(1, Math.max(0, (speed - 36) / 44) * 0.55 + boost * 0.92);
      heatGlow =
        dt > 0
          ? T.MathUtils.damp(heatGlow, targetHeat, targetHeat > heatGlow ? 4.5 : 1.05, dt)
          : targetHeat;
      bike.heat.color.setRGB(0.9 + heatGlow * 3.1, 0.14 + heatGlow * 0.8, 0.03 + heatGlow * 0.12);
      bike.heat.opacity = 0.15 + heatGlow * 0.78;
    }
    if (bike.tail) {
      if (boost) {
        bike.tail.color.setHex(FLOW_TAIL_COLORS[flowTier]);
        bike.tail.intensity = 3.7 + 3 * launch;
        bike.tail.distance = 3.9;
      } else {
        bike.tail.color.setHex(0xff1910);
        bike.tail.intensity = 0.85 + brakeGlow * 2.95;
        bike.tail.distance = 2.1 + brakeGlow * 1.9;
      }
    }
    // Rider hang-off, knee-down, aero tuck & apex look.
    const hangWeight = crash ? 0 : T.MathUtils.smoothstep(Math.abs(lean), 0.22, 0.78);
    const inside = -Math.sign(lean);
    body.position.set(
      inside * hangWeight * 0.165,
      Math.sin(time * 22) * 0.005 - 0.048 * boost - hangWeight * 0.042,
      0,
    );
    body.rotation.set(0, 0, -lean * 0.085 - dir * stun * 0.59);
    if (crash) {
      body.position.set(
        dir * Math.min(1.35, fall * 4),
        Math.abs(Math.sin(fall * 4.6)) * Math.max(0, 1.32 - fall),
        fall * 3.1,
      );
      body.rotation.x = Math.min(4.4, fall * 5.8);
      body.rotation.z = dir * 0.6;
    }
    const extend = phase < 0 ? 0 : Math.min(1, 0.46 + phase * 1.7, 2 - phase);
    const pull = phase < 0 ? 1 + phase : 0;
    torso.rotation.set(
      -0.647 - 0.24 * boost + 0.19 * extend - hangWeight * 0.08,
      0.12 * side * (pull - extend) - inside * hangWeight * 0.14,
      lean * 0.26 - side * extend * 0.26,
    );
    head.rotation.set(
      0.47 + boost * 0.14,
      -side * extend * 0.83 + lean * 0.45 * (1 - extend),
      lean * -0.32,
    );
    head.position.y = 0.73 + Math.sin(time * 7) * 0.006;
    for (let j = 0; j < 2; j++) {
      const { joint, end, d } = arms[j];
      const attack = side === d && w !== 1 ? extend : 0;
      joint.rotation.set(
        0,
        -d * (attack * 0.7 + pull * 0.19),
        d * (attack * 1.1 + (side === d ? pull * 0.55 : 0)),
      );
      end.rotation.set(0.48 * attack, -d * attack * 0.84, d * 0.35 * attack);
      if (attack) {
        hand
          .set(-d * 0.045, -0.063, -0.437)
          .applyQuaternion(end.quaternion)
          .add(end.position)
          .applyQuaternion(joint.quaternion)
          .add(joint.position);
      }
      const kick = side === d && w === 1 ? extend : 0;
      const kneeOut = !crash && d === inside ? hangWeight * (1 - kick) : 0;
      const leg = legs[j];
      leg.joint.rotation.set(
        0.14 * kneeOut,
        -d * (kick * 0.91 + kneeOut * 0.64),
        d * (kick * 0.53 + kneeOut * 0.28),
      );
      leg.end.rotation.set(
        kick * 0.48 - 0.16 * kneeOut,
        d * (kick * 1.74 + kneeOut * 0.18),
        d * (kick * 0.75 - kneeOut * 0.22),
      );
    }
    for (let j = 0; j < 2; j++) {
      const weapon = gear[j];
      weapon.visible = !!side && w === j + 2 && phase >= 0 && phase < 1.73;
      if (weapon.visible) {
        weapon.position.copy(hand);
        weapon.rotation.set(0.16, -side * (phase - 0.47) * 1.85, -side * extend * 1.44, "YXZ");
      }
    }
  }
  return {
    root,
    update,
    chassis,
    exhaust: bike.flames,
    contact: bike.contact,
    tip(side: number, w: number) {
      return w > 1 ? gear[w - 2] : (w ? legs : arms)[side === 1 ? 1 : 0].end;
    },
  };
}
