-- V17__professional_words.sql: the words that the landing page began with, in a more professional tone.
-- Only what the office has not changed itself: whoever wrote own words keeps them

set search_path to app;

update hero_slides set
  title = 'Professional laundry care,', title_bn = 'পেশাদার লন্ড্রি সেবা,',
  title_end = 'delivered to your door', title_end_bn = 'আপনার দোরগোড়ায়',
  text = 'Book a pickup online. We collect, clean, press and return your clothes, and you can follow your order at every step.',
  text_bn = 'অনলাইনে পিকআপ বুক করুন। আমরা কাপড় সংগ্রহ করে যত্নের সঙ্গে ধুয়ে, ইস্ত্রি করে পৌঁছে দিই। প্রতিটি ধাপে অর্ডারের অবস্থা দেখতে পারবেন।'
where changed_by is null and title = 'Your clothes, washed and ironed,';

update hero_slides set
  title = 'No time for laundry?', title_bn = 'কাপড় ধোয়ার সময় নেই?',
  title_end = 'We collect from your door', title_end_bn = 'আমরাই সংগ্রহ করব',
  text = 'Choose a pickup time that suits you. No trips to the shop and no waiting in line.',
  text_bn = 'আপনার সুবিধামতো সময় নির্বাচন করুন। দোকানে যাওয়া বা লাইনে অপেক্ষার প্রয়োজন নেই।'
where changed_by is null and title = 'No time for the laundry?';

update hero_slides set
  title = 'From everyday shirts', title_bn = 'প্রতিদিনের শার্ট থেকে',
  title_end = 'to wedding sarees', title_end_bn = 'বিয়ের শাড়ি পর্যন্ত',
  text = 'Washing, ironing, steam pressing and dry cleaning, with the right care for every fabric.',
  text_bn = 'ধোয়া, ইস্ত্রি, স্টিম ও ড্রাই ক্লিনিং। প্রতিটি কাপড়ের জন্য উপযুক্ত যত্ন।'
where changed_by is null and title = 'From the everyday shirt';

update service_categories set description = x.description, description_bn = x.description_bn
from (values
  ('wash',      'Everyday washing with careful sorting and folding.', 'Careful washing, sorted by fabric and neatly folded.',  'যত্নের সঙ্গে বাছাই, ধোয়া ও পরিপাটি ভাঁজ।'),
  ('dry_clean', 'Gentle dry cleaning for premium garments.',          'Gentle dry cleaning for premium garments.',             'মূল্যবান কাপড়ের জন্য কোমল ড্রাই ক্লিনিং।'),
  ('iron',      'Sharp pressing and crease care.',                    'Crisp, professional pressing.',                         'পরিপাটি ও নিখুঁত ইস্ত্রি।'),
  ('wash_iron', 'Complete washing and pressing bundle.',              'Complete washing and ironing in one service.',          'ধোয়া ও ইস্ত্রির সম্পূর্ণ সেবা।'),
  ('steam',     'Steam refresh for delicate garments.',               'Steam pressing for delicate garments.',                 'সংবেদনশীল কাপড়ের জন্য স্টিম ইস্ত্রি।')
) x(code, was, description, description_bn)
where service_categories.code = x.code and service_categories.description = x.was;
