import PixelSolitaireImg from '../assets/PixelSolitaire_new.png';
import GarminAppImg from '../assets/jwbBlock_updated.png';
import PulseCheckImg from '../assets/pulseCheck_new.png'

export type Project = {
  id: string;
  title: string;
  subtitle: string;
  description: string;
  img: string;
  /**
   * If true, this project appears on the Home page "featured" carousel/section.
   * All projects (featured or not) will appear on the full Projects page.
   */
  featured?: boolean;
  tags?: string[];
  year?: number | string;
  links?: { label: string; href: string }[];
};

export const projects: Project[] = [
    {
    id: 'pulse-check',
    title: 'PulseCheck',
    subtitle: 'Healthcare Analysis WebApp',
    description:
      'EC2 deployed full-stack healthcare analytics platform leveraging large-scale nationwide ICU and behavioral health datasets to analyze patient outcomes by demographics, drug treatments, lifestyle behaviors, and more.',
    img: PulseCheckImg,
    featured: true,
    tags: ['Amazon EC2', 'PostgreSQL', 'JavaScript', 'React'],
    year: 2024,
    links: [{ label: 'GitHub ↗', href: 'https://github.com/jwbmarten/Pulse-Check' }],
  },
  {
    id: 'garmin-watchface',
    title: 'jwBlock',
    subtitle: 'Embedded Garmin Watch Face',
    description:
      'A custom Garmin watch face written in MonkeyC (proprietary, object-oriented programming language developed by Garmin) that collects and displays biometrics in real time.',
    img: GarminAppImg,
    featured: true,
    tags: ['MonkeyC', 'Embedded'],
    year: 2024,
    links: [{ label: 'GitHub ↗', href: 'https://github.com/jwbmarten/jwblock' }],
  },
  {
    id: 'pixel-solitaire',
    title: 'Pixel Solitaire',
    subtitle: 'Java Computer Game',
    description:
      'A desktop Solitaire game built with LibGDX (Java) - a simple game rendering engine. All game logic, controls, and menus otherwise built from scratch.',
    img: PixelSolitaireImg,
    featured: true,
    tags: ['Java', 'LibGDX', 'Game'],
    year: 2023,
    links: [
      { label: 'GitHub ↗', href: 'https://github.com/jwbmarten/PixelSolitaireREDUX' },
    ],
  },
];

export default projects;
